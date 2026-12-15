package webtor.app

/** RAM-only playback: normal devices use Media3's selected-track allocator targets. */
internal object OnlineBackgroundPolicy {
    const val BUFFER_MS = 50_000
    const val RETAIN_MS = 120_000L
    const val IDLE_SERVICE_MS = 120_000L
    private const val MIB = 1_048_576L

    /** Null leaves Media3's automatic video/audio target intact. A conservative override is
     * reserved for small app heaps or genuine system memory pressure, not large RAM devices. */
    fun constrainedTargetBytes(heap: Long, availableRam: Long, lowMemory: Boolean): Int? {
        if (!lowMemory && heap >= 192 * MIB && (availableRam <= 0L || availableRam >= 512 * MIB)) return null
        val safeHeap = heap.coerceAtLeast(0L)
        val system = if (availableRam > 0L) availableRam / 8 else safeHeap / 3
        return minOf(safeHeap / 2, system, 48 * MIB)
            .coerceIn(8 * MIB, 48 * MIB).toInt()
    }

    /** Do not turn a silent/unknown video into an empty player; wait for audio availability. */
    fun disableVideo(visible: Boolean, backgroundRunning: Boolean, hasAudio: Boolean): Boolean =
        !visible && backgroundRunning && hasAudio

    fun keepPlaying(enabled: Boolean, serviceReady: Boolean, serviceRequested: Boolean): Boolean =
        enabled && (serviceReady || serviceRequested)

    fun keepAfterDetach(enabled: Boolean, serviceReady: Boolean, serviceRequested: Boolean): Boolean =
        keepPlaying(enabled, serviceReady, serviceRequested)

    fun evict(visible: Boolean, serviceReady: Boolean, elapsed: Long, lowMemory: Boolean): Boolean =
        !visible && !serviceReady && (lowMemory || elapsed >= RETAIN_MS)
}
