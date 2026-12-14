package webtor.app

import kotlin.random.Random

/** Pure, application-owned queue; extractor URLs and media sources do not belong here. */
internal enum class QueueOrigin { USER, PLAYLIST, RELATED }
internal enum class QueueRepeat { OFF, ONE, ALL }
internal data class QueueEntry(val id: String, val mediaKey: String, val origin: QueueOrigin) {
    init { require(id.isNotBlank() && mediaKey.isNotBlank()) }
}
internal data class OnlineQueueState(
    val current: QueueEntry,
    val explicit: List<QueueEntry>,
    val played: Set<String>,
    val priority: List<String> = emptyList(),
    val history: List<QueueEntry> = emptyList(),
    val related: List<QueueEntry> = emptyList(),
    val visited: List<String> = emptyList(),
    val forward: List<QueueEntry> = emptyList(),
    val repeat: QueueRepeat = QueueRepeat.OFF,
    val shuffleSeed: Long? = null,
    val autoplay: Boolean = false,
    val foreground: Boolean = true,
    val generation: Long = 1L,
    val ended: Boolean = false,
)

/** Returns state only; the caller owns playback, persistence and side effects. */
internal object OnlineQueuePolicy {
    const val MAX_ENTRIES = 500
    const val MAX_RELATED = 20

    fun start(entries: List<QueueEntry>, selectedId: String): OnlineQueueState {
        require(entries.size in 1..MAX_ENTRIES)
        require(entries.map { it.id }.distinct().size == entries.size)
        require(entries.none { it.origin == QueueOrigin.RELATED })
        val selected = entries.first { it.id == selectedId }
        val throughSelected = entries.take(entries.indexOf(selected) + 1).map { it.id }.toSet()
        return OnlineQueueState(selected, entries.toList(), throughSelected, visited = listOf(selected.mediaKey))
    }

    fun append(s: OnlineQueueState, entry: QueueEntry, playNext: Boolean = false): OnlineQueueState {
        if (entry.origin == QueueOrigin.RELATED || s.explicit.size >= MAX_ENTRIES ||
            entry.id == s.current.id || s.explicit.any { it.id == entry.id } ||
            s.history.any { it.id == entry.id } || s.forward.any { it.id == entry.id } || s.related.any { it.id == entry.id }) return s
        return s.copy(explicit = s.explicit + entry,
            priority = if (playNext) listOf(entry.id) + s.priority else s.priority)
    }

    fun prioritize(s: OnlineQueueState, id: String): OnlineQueueState {
        if (id == s.current.id || s.explicit.none { it.id == id }) return s
        return s.copy(played = s.played - id, forward = s.forward.filterNot { it.id == id }, priority = listOf(id) + s.priority.filterNot { it == id })
    }

    fun remove(s: OnlineQueueState, id: String): OnlineQueueState {
        if (id == s.current.id) return s // Playing item remains until explicit transition.
        return s.copy(explicit = s.explicit.filterNot { it.id == id },
            played = s.played - id, priority = s.priority.filterNot { it == id },
            history = s.history.filterNot { it.id == id },
            forward = s.forward.filterNot { it.id == id }, related = s.related.filterNot { it.id == id })
    }

    fun move(s: OnlineQueueState, id: String, toIndex: Int): OnlineQueueState {
        val from = s.explicit.indexOfFirst { it.id == id }
        if (from < 0 || toIndex !in s.explicit.indices) return s
        val list = s.explicit.toMutableList()
        list.add(toIndex, list.removeAt(from))
        return s.copy(explicit = list.toList())
    }

    fun related(s: OnlineQueueState, generation: Long, candidates: List<QueueEntry>): OnlineQueueState {
        if (generation != s.generation || !s.foreground) return s
        val blocked = s.visited.toSet() + s.explicit.map { it.mediaKey } + s.current.mediaKey
        val occupiedIds = (s.explicit + s.history + listOf(s.current) + s.forward).map { it.id }.toSet()
        return s.copy(related = candidates.asSequence()
            .filter { it.origin == QueueOrigin.RELATED && it.mediaKey !in blocked && it.id !in occupiedIds }
            .distinctBy { it.mediaKey }.distinctBy { it.id }.take(MAX_RELATED).toList())
    }

    /** Call when replacing a source/player, including same-item quality/retry; old callbacks become stale. */
    fun newAttempt(s: OnlineQueueState): OnlineQueueState = s.copy(generation = s.generation + 1, ended = false)

    fun foreground(s: OnlineQueueState, active: Boolean): OnlineQueueState =
        if (active == s.foreground) s else s.copy(foreground = active, generation = s.generation + 1)

    fun ended(s: OnlineQueueState, generation: Long): OnlineQueueState {
        if (generation != s.generation || !s.foreground || s.ended) return s
        if (!s.autoplay) return s.copy(ended = true)
        if (s.repeat == QueueRepeat.ONE) return newAttempt(s)
        return next(s).let { if (it == s) s.copy(ended = true) else it }
    }

    /** Manual Next ignores autoplay and repeat-one; suggestions only follow exhausted explicit entries. */
    fun next(s: OnlineQueueState): OnlineQueueState {
        if (!s.foreground) return s
        val remaining = s.explicit.filter { it.id !in s.played && it.id != s.current.id }
        val priority = s.priority.firstNotNullOfOrNull { id -> remaining.firstOrNull { it.id == id } }
        if (priority != null) return advance(s, priority)
        s.forward.firstOrNull()?.let { return advance(s.copy(forward = s.forward.drop(1)), it) }
        val next = ordered(remaining, s.shuffleSeed).firstOrNull()
        if (next != null) return advance(s, next)
        if (s.repeat == QueueRepeat.ALL && s.explicit.isNotEmpty()) {
            val choices = s.explicit.filterNot { it.id == s.current.id }.ifEmpty { s.explicit }
            val first = ordered(choices, s.shuffleSeed).first()
            return if (first.id == s.current.id) newAttempt(s.copy(played = setOf(first.id)))
                else advance(s.copy(played = emptySet()), first)
        }
        val suggestion = s.related.firstOrNull { it.mediaKey !in s.visited && it.mediaKey != s.current.mediaKey }
        return if (suggestion != null) advance(s, suggestion) else s
    }

    fun previous(s: OnlineQueueState, positionMs: Long): OnlineQueueState {
        if (!s.foreground) return s
        if (positionMs > 3_000L) return newAttempt(s)
        val prior = s.history.lastOrNull() ?: return newAttempt(s)
        return s.copy(current = prior, history = s.history.dropLast(1),
            forward = (listOf(s.current) + s.forward).take(MAX_ENTRIES), related = emptyList(),
            visited = visit(s.visited, prior.mediaKey), generation = s.generation + 1, ended = false)
    }

    fun select(s: OnlineQueueState, id: String): OnlineQueueState {
        if (!s.foreground || id == s.current.id) return s
        val entry = (s.explicit + s.forward + s.related).firstOrNull { it.id == id } ?: return s
        return advance(s.copy(forward = emptyList()), entry)
    }

    private fun advance(s: OnlineQueueState, entry: QueueEntry): OnlineQueueState {
        val nextPlayed = if (s.explicit.any { it.id == entry.id }) s.played + entry.id else s.played
        return s.copy(current = entry, played = nextPlayed, priority = s.priority.filterNot { it == entry.id },
            history = (s.history + s.current).takeLast(MAX_ENTRIES), related = emptyList(),
            visited = visit(s.visited, entry.mediaKey), generation = s.generation + 1, ended = false)
    }

    private fun visit(previous: List<String>, key: String): List<String> =
        (previous.filterNot { it == key } + key).takeLast(MAX_ENTRIES)

    fun ordered(entries: List<QueueEntry>, seed: Long?): List<QueueEntry> =
        if (seed == null) entries else entries.sortedWith(compareBy<QueueEntry> {
            Random(seed xor it.id.hashCode().toLong()).nextLong()
        }.thenBy { it.id })
}
