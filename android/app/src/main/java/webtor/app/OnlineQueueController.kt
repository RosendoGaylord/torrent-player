package webtor.app

import java.util.UUID

/** Metadata only: never retain expiring media URLs in a queue. */
internal class OnlineQueueController(initial: OnlineResult, initialItems: List<OnlineResult> = emptyList()) {
    private val metadata = LinkedHashMap<String, OnlineResult>()
    private fun entry(item: OnlineResult, origin: QueueOrigin): QueueEntry {
        val key = item.page
        metadata[key] = item
        return QueueEntry(UUID.randomUUID().toString(), key, origin)
    }
    private val start = entry(initial, QueueOrigin.USER)
    var state = OnlineQueuePolicy.start(listOf(start) + initialItems.asSequence()
        .filter { it.page != initial.page && OnlineService.fromPage(it.page) != null }
        .distinctBy { it.page }.take(OnlineQueuePolicy.MAX_ENTRIES - 1)
        .map { entry(it, QueueOrigin.USER) }.toList(), start.id)
        private set

    fun item(entry: QueueEntry = state.current): OnlineResult? = metadata[entry.mediaKey]
    fun upcoming(): List<Pair<QueueEntry, OnlineResult>> {
        val explicit = state.explicit.filter { it.id != state.current.id && it.id !in state.played }
        return (state.priority.mapNotNull { id -> explicit.firstOrNull { it.id == id } } +
            state.forward + explicit + state.related).distinctBy { it.id }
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
        val suggestion = state.related.firstOrNull { it.id == id } ?: return
        val media = item(suggestion) ?: return
        append(media, priority)
        if (state.explicit.any { it.mediaKey == media.page }) remove(id)
    }
    fun append(item: OnlineResult, priority: Boolean = false) {
        if (OnlineService.fromPage(item.page) == null) return
        state = OnlineQueuePolicy.append(state, entry(item, QueueOrigin.USER), priority)
        prune()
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
