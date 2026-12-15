package webtor.app

/** App-level pacing; does not alter player buffering or socket settings. */
internal object OnlineDownloadRate {
    val limitsKiB = listOf(0, 256, 512, 1024, 2048, 4096, 8192)
    enum class Playback { IDLE, PLAYING, BUFFERING }
    fun normalize(kib: Int): Int = kib.takeIf { it in limitsKiB } ?: 0
    fun effectiveBytes(kib: Int, prioritize: Boolean, playback: Playback): Long {
        val manual = normalize(kib).toLong() * 1024
        val adaptive = if (!prioritize) 0L else when (playback) {
            Playback.IDLE -> 0L
            Playback.PLAYING -> 1024L * 1024
            Playback.BUFFERING -> 128L * 1024
        }
        return when { manual == 0L -> adaptive; adaptive == 0L -> manual; else -> minOf(manual, adaptive) }
    }
    fun remainingNanos(bytes: Int, elapsedNanos: Long, limitBytes: Long): Long {
        require(bytes in 0..65536 && elapsedNanos >= 0 && limitBytes >= 0)
        if (limitBytes == 0L || bytes == 0) return 0L
        return ((bytes.toLong() * 1_000_000_000L + limitBytes - 1) / limitBytes - elapsedNanos).coerceAtLeast(0)
    }
    fun etaSeconds(bytes: Long, total: Long, speed: Long): Long? =
        if (bytes < 0 || total < bytes || total <= 0 || speed <= 0) null
        else (total - bytes) / speed + if ((total - bytes) % speed == 0L) 0 else 1
}

/** Shared virtual clock for all response bodies. No sleeping under the lock. */
internal class DownloadBudget {
    val requests = java.util.concurrent.Semaphore(OnlineDownloadPolicy.MAX_CONNECTIONS, true)
    private var next: Long? = null
    @Synchronized fun reserve(bytes: Int, limit: Long, now: Long): Long {
        if (limit == 0L) {
            next = null
            return now
        }
        val start = maxOf(now, next ?: now)
        return (start + OnlineDownloadRate.remainingNanos(bytes, 0L, limit)).also { next = it }
    }
}

internal class DownloadGrouping(initial: Int) {
    private var span = initial.coerceIn(1, 4)
    private var fast = 0
    @Synchronized fun observe(bytes: Long, elapsed: Long): Int {
        if (elapsed >= 1_500_000_000L) {
            span = maxOf(1, span / 2)
            fast = 0
        } else if (elapsed in 1..350_000_000L && bytes >= span * OnlineDownloadPolicy.BLOCK_BYTES) {
            if (++fast >= 3) {
                span = minOf(4, span + 1)
                fast = 0
            }
        } else fast = 0
        return span
    }
}
