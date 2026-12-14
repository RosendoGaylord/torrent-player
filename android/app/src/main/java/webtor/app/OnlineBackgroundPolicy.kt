package webtor.app

/** Pure policy: time targets are best effort, with a soft byte threshold for VOD. */
internal object OnlineBackgroundPolicy {
    const val BUFFER_MS = 60_000
    const val RETAIN_MS = 120_000L
    const val IDLE_SERVICE_MS = 120_000L
    private const val MIB = 1_048_576L

    fun targetBytes(heap: Long, availableRam: Long): Int {
        val safeHeap = heap.coerceAtLeast(0L)
        val system = if (availableRam > 0) availableRam / 8 else safeHeap / 3
        return minOf(safeHeap / 2, system, 192 * MIB)
            .coerceIn(16 * MIB, 192 * MIB).toInt()
    }

    fun keepPlaying(enabled: Boolean, serviceReady: Boolean, serviceRequested: Boolean): Boolean =
        enabled && (serviceReady || serviceRequested)

    fun evict(visible: Boolean, serviceReady: Boolean, elapsed: Long, lowMemory: Boolean): Boolean =
        !visible && !serviceReady && (lowMemory || elapsed >= RETAIN_MS)
}
