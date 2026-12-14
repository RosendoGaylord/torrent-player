package webtor.app

/** A bounded startup-stall detector. Time is monotonic; one instance per player. */
internal class OnlineStartupRecovery {
    private var since = -1L
    private var lastPosition = -1L
    private var lastBuffered = -1L

    fun shouldReopen(now: Long, position: Long, buffered: Long, eligible: Boolean): Boolean {
        if (!eligible || position !in 0L..12_000L || buffered < position) {
            reset()
            return false
        }
        if (since < 0L || now < since || position != lastPosition ||
            buffered < lastBuffered || buffered - lastBuffered >= 250L) {
            since = now
            lastPosition = position
            lastBuffered = buffered
            return false
        }
        return now - since >= if (position < 1_000L) 15_000L else 8_000L
    }

    fun reset() {
        since = -1L
        lastPosition = -1L
        lastBuffered = -1L
    }
}
