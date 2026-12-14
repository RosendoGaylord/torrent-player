package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlinePlaybackTimingTest {
    @Test fun startupStallAndSeekAreSeparate() {
        val t = OnlinePlaybackTiming()
        t.observe(100, true, true, false)
        t.observe(1000, true, true, false)
        assertNull(t.startupMs)
        assertEquals(0, t.stalls)
        t.observe(1800, true, false, true)
        assertEquals(1700L, t.startupMs)
        t.observe(2200, true, true, false)
        t.observe(2500, true, true, false)
        assertEquals(1, t.stalls)
        assertEquals(500L, t.totalStalledMs(2700))
        t.observe(3000, true, false, true)
        assertEquals(800L, t.totalStalledMs(9000))
        t.seek(3100)
        t.observe(3200, true, true, false)
        assertEquals(1, t.stalls)
        t.observe(3400, true, false, true)
        assertEquals(300L, t.lastSeekMs)
        assertEquals(1, t.completedSeeks)
        t.observe(4000, true, true, false)
        t.observe(4200, false, true, false)
        assertEquals(2, t.stalls)
        assertEquals(1000L, t.totalStalledMs(10000))
    }

    @Test fun pausedTimeAndCancelledSeeksAreNotMeasured() {
        val t = OnlinePlaybackTiming()
        t.observe(100, true, true, false)
        t.observe(500, false, true, false)
        t.observe(5000, true, true, false)
        t.observe(5300, true, false, true)
        assertEquals(300L, t.startupMs)
        assertEquals(0, t.stalls)
        t.seek(6000)
        t.observe(6100, false, true, false)
        t.observe(7000, true, false, true)
        assertEquals(0, t.completedSeeks)
        assertNull(t.lastSeekMs)
    }
}
