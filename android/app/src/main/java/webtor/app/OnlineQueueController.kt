package webtor.app

import java.util.UUID

/** Metadata only: never retain expiring media URLs in a queue. */
internal class OnlineQueueController(initial: OnlineResult, initialItems: List<OnlineResult> = emptyList(), playlist: Boolean = false) {
    private val metadata = LinkedHashMap<String, OnlineResult>()
    private fun entry(item: OnlineResult, origin: QueueOrigin): QueueEntry {
        val key = item.page
        metadata[key] = item
        return QueueEntry(UUID.randomUUID().toString(), key, origin)
    }
    private val origin = if (playlist) QueueOrigin.PLAYLIST else QueueOrigin.USER
    private val start = entry(initial, origin)
    private val validTail = initialItems.asSequence().filter { OnlineService.fromPage(it.page) != null }
    var state = OnlineQueuePolicy.start(listOf(start) + (if (playlist) validTail else
        validTail.filter { it.page != initial.page }.distinctBy { it.page })
        .take(OnlineQueuePolicy.MAX_ENTRIES - 1).map { entry(it, origin) }.toList(), start.id)
        private set

    fun snapshot(): OnlineQueueSnapshot {
        val durable = (state.explicit + state.current).distinctBy { it.id }
            .take(OnlineQueuePolicy.MAX_ENTRIES + 1)
        val ids = durable.map { it.id }.toSet()
        val keys = durable.map { it.mediaKey }.toSet()
        return OnlineQueueSnapshot(state.copy(explicit = durable.filter { it.origin != QueueOrigin.RELATED },
            history = state.history.filter { it.id in ids }, forward = state.forward.filter { it.id in ids },
            priority = state.priority.filter { it in ids }, related = emptyList()),
            metadata.filterKeys { it in keys })
    }
    companion object {
        fun restore(snapshot: OnlineQueueSnapshot): OnlineQueueController? {
            val s = snapshot.state
            val all = (s.explicit + s.current + s.history + s.forward).distinctBy { it.id }
            if (s.explicit.size > OnlineQueuePolicy.MAX_ENTRIES || all.size > OnlineQueuePolicy.MAX_ENTRIES + 1 ||
                all.any { e -> snapshot.metadata[e.mediaKey]?.let {
                    it.page == e.mediaKey && (OnlineService.fromPage(it.page) != null || isRetiredOnlinePage(it.page))
                } != true }) return null
            // Never apply the saved position of a removed service to a different item.
            val initial = snapshot.metadata[s.current.mediaKey]?.takeIf { OnlineService.fromPage(it.page) != null } ?: return null
            val retired = all.filter { isRetiredOnlinePage(it.mediaKey) }.map { it.id }.toSet()
            val compatible = s.copy(
                explicit = s.explicit.filterNot { it.id in retired },
                history = s.history.filterNot { it.id in retired },
                forward = s.forward.filterNot { it.id in retired },
                played = s.played - retired,
                priority = s.priority.filterNot { it in retired },
                visited = s.visited.filterNot(::isRetiredOnlinePage),
                related = emptyList(), foreground = false, generation = 1L,
            )
            return OnlineQueueController(initial).apply {
                metadata.clear()
                metadata.putAll(snapshot.metadata.filterKeys { OnlineService.fromPage(it) != null })
                state = compatible
                prune()
            }
        }
    }

    fun item(entry: QueueEntry = state.current): OnlineResult? = metadata[entry.mediaKey]
    fun upcoming(): List<Pair<QueueEntry, OnlineResult>> {
        val explicit = state.explicit.filter { it.id != state.current.id && it.id !in state.played }
        return (state.priority.mapNotNull { id -> explicit.firstOrNull { it.id == id } } +
            state.forward + OnlineQueuePolicy.ordered(explicit, state.shuffleSeed) + state.related).distinctBy { it.id }
            .mapNotNull { e -> item(e)?.let { e to it } }
    }
    fun resolved(current: OnlineResult, suggestions: List<OnlineResult>) {
        metadata[state.current.mediaKey] = current.copy(page = state.current.mediaKey)
        val candidates = suggestions.asSequence().filter {
            OnlineService.fromPage(it.page) == OnlineService.fromPage(current.page) &&
                it.page != state.current.mediaKey
        }.distinctBy { it.page }.take(OnlineQueuePolicy.MAX_RELATED)
            .map { entry(it, QueueOrigin.RELATED) }.toList()
        state = OnlineQueuePolicy.related(state, state.generation, candidates)
        prune()
    }
    fun enqueueSuggestion(id: String, priority: Boolean) {
        if (priority && state.explicit.any { it.id == id }) { state = OnlineQueuePolicy.prioritize(state, id); return }
        val suggestion = state.related.firstOrNull { it.id == id } ?: return
        val media = item(suggestion) ?: return
        val before = state.explicit.size
        append(media, priority)
        if (state.explicit.size > before) remove(id)
    }
    fun append(item: OnlineResult, priority: Boolean = false) {
        if (OnlineService.fromPage(item.page) == null) return
        state = OnlineQueuePolicy.append(state, entry(item, QueueOrigin.USER), priority)
        prune()
    }
    fun move(id: String, delta: Int) {
        val index = state.explicit.indexOfFirst { it.id == id }
        if (index >= 0) state = OnlineQueuePolicy.move(state, id, index + delta)
    }
    fun remove(id: String) { state = OnlineQueuePolicy.remove(state, id); prune() }
    fun select(id: String) = transition(OnlineQueuePolicy.select(state, id))
    fun next() = transition(OnlineQueuePolicy.next(state))
    fun previous(position: Long) = transition(OnlineQueuePolicy.previous(state, position))
    fun ended(token: Long) = transition(OnlineQueuePolicy.ended(state, token))
    fun newAttempt() { state = OnlineQueuePolicy.newAttempt(state) }
    fun foreground(active: Boolean) { state = OnlineQueuePolicy.foreground(state, active) }
    fun autoplay(enabled: Boolean) { state = state.copy(autoplay = enabled) }
    fun repeat() {
        state = state.copy(repeat = when (state.repeat) {
            QueueRepeat.OFF -> QueueRepeat.ONE
            QueueRepeat.ONE -> QueueRepeat.ALL
            QueueRepeat.ALL -> QueueRepeat.OFF
        })
    }
    fun shuffle() { state = state.copy(shuffleSeed = if (state.shuffleSeed == null) kotlin.random.Random.nextLong() else null) }
    private fun transition(next: OnlineQueueState): OnlineResult? {
        val changed = next.generation != state.generation
        state = next
        val selected = if (changed) item() else null
        prune()
        return selected
    }
    private fun prune() {
        val keep = (state.explicit + state.history + state.forward + state.related + state.current)
            .map { it.mediaKey }.toSet()
        metadata.keys.retainAll(keep)
    }
}

internal data class OnlineQueueSnapshot(val state: OnlineQueueState, val metadata: Map<String, OnlineResult>)
