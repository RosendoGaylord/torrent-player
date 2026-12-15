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
