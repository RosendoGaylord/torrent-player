package webtor.app

/**
 * Reserve memory for Android, peer connections and decoding before sizing caches.
 * The numbers come from shared/policy.json (ramCache.auto), where the rule is written out.
 */
fun autoRamCacheMiB(
    totalBytes: Long,
    availableBytes: Long,
    lowMemoryThresholdBytes: Long,
    lowRamDevice: Boolean,
    activeTransfers: Int,
): Int {
    val auto = Policy.ramCache.auto
    if (lowRamDevice || totalBytes <= 0L) return auto.minMiB
    val reserve = maxOf(lowMemoryThresholdBytes.coerceAtLeast(0L), totalBytes / auto.reserveTotalDivisor)
    val available = (availableBytes.coerceAtLeast(0L) - reserve).coerceAtLeast(0L)
    val totalBudget = minOf(totalBytes / auto.budgetTotalDivisor, available / auto.budgetAvailableDivisor)
    val perTransferMiB = totalBudget / activeTransfers.coerceAtLeast(1) / (1024L * 1024L)
    // At most auto.maxMiB (128): measured on a 7.6 GB phone, 256 MiB pushed the whole phone into
    // swap during playback and made picture in picture lag. 128 MiB still streams smoothly.
    return auto.autoStepsMiB.firstOrNull { it <= perTransferMiB } ?: auto.minMiB
}


/** Auto RAM v142: per-torrent budget; not an RSS/heap limit. Storage can
 * require more for its minimum piece window and defers eviction safely. */
internal data class RamBudgetSample(
    val totalBytes: Long,
    val availableBytes: Long,
    val thresholdBytes: Long,
    val lowMemory: Boolean,
    val residentTransfers: Int,
    val playbackCount: Int,
    val mode: PerformanceMode,
    val estimatedMediaBytesPerSecond: Long = 0,
)

internal const val AUTO_RAM_SAMPLE_MS = 20_000L
private const val MIB = 1024L * 1024L

internal data class RamBudget(val targetMiB: Int, val pressure: Boolean)

/** Conservative shared headroom calculation. Reserve Android's threshold,
 * at least 20% of physical RAM, and the chosen player read-ahead capacity.
 * Unknown media rates use the profile baseline. Known file size/duration is
 * an average-rate estimate only, not a promise of future bitrate. */
internal fun predictiveRamBudget(sample: RamBudgetSample): RamBudget {
    val total = sample.totalBytes.coerceAtLeast(0)
    val available = sample.availableBytes.coerceIn(0, total)
    val threshold = sample.thresholdBytes.coerceIn(0, total)
    val reserve = maxOf(total / 5, threshold + minOf(256 * MIB, total - threshold))
    val player = (sample.mode.forwardMiB + sample.mode.backMiB).toLong() * MIB *
        sample.playbackCount.coerceIn(0, 16)
    val headroom = (available - reserve - player).coerceAtLeast(0)
    val pressure = sample.lowMemory || total == 0L || headroom < 128 * MIB
    if (pressure) return RamBudget(64, true)
    val (baseline, cap) = when (sample.mode) {
        PerformanceMode.Balanced -> 128 to 128
        PerformanceMode.Turbo -> 256 to 384
        PerformanceMode.Cinema4K -> 384 to 512
        PerformanceMode.WeakNetwork -> 192 to 256
        PerformanceMode.BatterySaver -> 64 to 64
    }
    val demandMiB = (sample.estimatedMediaBytesPerSecond.coerceIn(0, 64 * MIB) * 24 / MIB + 64)
        .coerceAtMost(cap.toLong()).toInt()
    val desired = maxOf(baseline, demandMiB).coerceAtMost(cap)
    val share = minOf(total / 8, headroom / 3) / sample.residentTransfers.coerceAtLeast(1) / MIB
    val limit = minOf(share, desired.toLong())
    val size = Policy.ramCache.stepsMiB.filter { it in 64..cap && it.toLong() <= limit }.maxOrNull() ?: 64
    return RamBudget(size, false)
}

/** Only distinct spaced observations count towards growth. A new resident
 * torrent or memory pressure can reduce the target immediately. Grow one
 * step at a time after three observations; normal shrink needs two. */
internal class PredictiveRamController {
    private var lastSampleAt: Long? = null
    private var pendingDirection = 0
    private var observations = 0
    private var lastResidents = 0

    fun reset() {
        lastSampleAt = null
        pendingDirection = 0
        observations = 0
        lastResidents = 0
    }

    fun choose(sample: RamBudgetSample, current: Int, nowMs: Long, initial: Boolean = false): Int {
        val budget = predictiveRamBudget(sample)
        val newResident = sample.residentTransfers > lastResidents
        lastResidents = sample.residentTransfers
        val direction = budget.targetMiB.compareTo(current)
        val profileCap = when (sample.mode) {
            PerformanceMode.Balanced -> 128
            PerformanceMode.Turbo -> 384
            PerformanceMode.Cinema4K -> 512
            PerformanceMode.WeakNetwork -> 256
            PerformanceMode.BatterySaver -> 64
        }
        if (initial || budget.pressure || (direction < 0 && (newResident || current > profileCap))) {
            pendingDirection = 0
            observations = 0
            lastSampleAt = nowMs
            return budget.targetMiB
        }
        if (direction == 0) {
            pendingDirection = 0
            observations = 0
            lastSampleAt = nowMs
            return current
        }
        if (direction != pendingDirection) {
            pendingDirection = direction
            observations = 0
        }
        val last = lastSampleAt
        if (last != null && nowMs - last < AUTO_RAM_SAMPLE_MS) return current
        lastSampleAt = nowMs
        observations++
        if (observations < if (direction > 0) 3 else 2) return current
        observations = 0
        return if (direction > 0) {
            Policy.ramCache.stepsMiB.filter { it > current && it <= budget.targetMiB }.minOrNull() ?: budget.targetMiB
        } else budget.targetMiB
    }
}

internal fun estimatedMediaRate(length: Long, durationMs: Long): Long {
    if (length <= 0 || durationMs <= 0) return 0
    return (length.toDouble() * 1000.0 / durationMs).coerceIn(0.0, (64 * MIB).toDouble()).toLong()
}
