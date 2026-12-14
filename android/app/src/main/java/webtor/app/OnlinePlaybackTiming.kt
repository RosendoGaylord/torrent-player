package webtor.app

/** Monotonic event-based timings for a single player/source attempt. */
internal class OnlinePlaybackTiming {
    private var requestedAt: Long? = null
    private var seekingAt: Long? = null
    private var stalledAt: Long? = null
    var startupMs: Long? = null
        private set
    var lastSeekMs: Long? = null
        private set
    var completedSeeks = 0
        private set
    var stalls = 0
        private set
    private var stalledMs = 0L

    fun seek(now: Long) {
        finishStall(now)
        if (startupMs != null) seekingAt = now
    }

    fun observe(now: Long, wantsPlay: Boolean, buffering: Boolean, playing: Boolean) {
        if (!wantsPlay) {
            if (startupMs == null) requestedAt = null
            seekingAt = null
            finishStall(now)
            return
        }
        if (startupMs == null) {
            val start = requestedAt ?: now.also { requestedAt = it }
            if (playing) startupMs = (now - start).coerceAtLeast(0L)
            return
        }
        seekingAt?.let { start ->
            if (playing) {
                lastSeekMs = (now - start).coerceAtLeast(0L)
                completedSeeks++
                seekingAt = null
            }
            return
        }
        if (buffering) {
            if (stalledAt == null) { stalledAt = now; stalls++ }
        } else finishStall(now)
    }

    private fun finishStall(now: Long) {
        stalledAt?.let { stalledMs += (now - it).coerceAtLeast(0L) }
        stalledAt = null
    }

    fun totalStalledMs(now: Long): Long = stalledMs + (stalledAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
}
