package webtor.app

import org.junit.Assert.*
import org.junit.Test

class PlaybackProfilerTest {
    @Test fun startupSeekAndStallAreSeparate() {
        var t = 0L
        val p = PlaybackProfiler { t }
        p.open()
        t = 2300
        p.restarted()
        assertEquals(2300L, p.snapshot().startupMs!!)
        t = 3000
        p.seek()
        p.gate(PlaybackGate.View(buffering = true, seekPending = true), false)
        t = 4500
        p.restarted()
        assertEquals(1500L, p.snapshot().lastSeekMs!!)
        assertEquals(0, p.snapshot().stalls)
        t = 5000
        p.gate(PlaybackGate.View(buffering = true), false)
        t = 6500
        p.gate(PlaybackGate.View(buffering = false), false)
        assertEquals(1, p.snapshot().stalls)
        assertEquals(1500L, p.snapshot().stallMs)
    }

    @Test fun pauseAndNewEpisodeReset() {
        var t = 0L
        val p = PlaybackProfiler { t }
        p.open()
        t = 1000
        p.restarted()
        p.gate(PlaybackGate.View(buffering = true), true)
        assertEquals(0, p.snapshot().stalls)
        p.network("a", 100)
        t = 2000
        p.open()
        assertTrue(p.snapshot().speeds.isEmpty())
        assertNull(p.snapshot().startupMs)
    }
}
