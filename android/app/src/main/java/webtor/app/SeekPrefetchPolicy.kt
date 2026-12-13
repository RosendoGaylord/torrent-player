package webtor.app

internal data class SeekPrefetchRange(val offset: Long, val length: Long)

/** A small, bounded advisory range around an average-bitrate estimate.
 * The player's real byte request, not this estimate, decides actual seeking.
 * Keep a little room before the target for a preceding keyframe. */
internal fun seekPrefetchRange(fileLength: Long, targetSeconds: Double, durationSeconds: Double,
    cacheMiB: Int, committed: Boolean): SeekPrefetchRange? {
    if (fileLength <= 0 || !targetSeconds.isFinite() || !durationSeconds.isFinite() || durationSeconds <= 0) return null
    val mib = 1L shl 20
    val fraction = (targetSeconds / durationSeconds).coerceIn(0.0, 1.0)
    val estimate = (fileLength.toDouble() * fraction).toLong().coerceIn(0, fileLength - 1)
    val rate = (fileLength.toDouble() / durationSeconds).coerceIn(0.0, (32 * mib).toDouble())
    val cap = minOf(if (committed) 24 * mib else 8 * mib, cacheMiB.coerceIn(16, 1024).toLong() * mib / 8)
    val ahead = (rate * if (committed) 4 else 2).toLong().coerceIn(256L shl 10, cap)
    val back = (rate * 0.75).toLong().coerceIn(128L shl 10, minOf(2 * mib, cap / 3))
    val start = (estimate - back).coerceAtLeast(0L)
    val length = minOf(cap, ahead + back, fileLength - start)
    return SeekPrefetchRange(start, length)
}
