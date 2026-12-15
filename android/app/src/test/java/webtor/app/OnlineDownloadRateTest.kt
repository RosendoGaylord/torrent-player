package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadRateTest {
    @Test fun effectiveRateAndPacing() {
        val p = OnlineDownloadRate
        for (kib in p.limitsKiB) {
            val manual = kib.toLong() * 1024
            assertEquals(manual, p.effectiveBytes(kib, true, OnlineDownloadRate.Playback.IDLE))
            assertEquals(manual, p.effectiveBytes(kib, false, OnlineDownloadRate.Playback.BUFFERING))
            assertEquals(if (manual == 0L) 1048576L else minOf(manual, 1048576L),
                p.effectiveBytes(kib, true, OnlineDownloadRate.Playback.PLAYING))
            assertEquals(if (manual == 0L) 131072L else minOf(manual, 131072L),
                p.effectiveBytes(kib, true, OnlineDownloadRate.Playback.BUFFERING))
        }
        assertEquals(0, p.normalize(-1))
        assertEquals(0, p.normalize(111))
        assertEquals(500000000L, p.remainingNanos(65536, 0, 131072))
        assertEquals(250000000L, p.remainingNanos(65536, 250000000, 131072))
        assertEquals(0L, p.remainingNanos(65536, 600000000, 131072))
        assertEquals(0L, p.remainingNanos(65536, 0, 0))
        assertEquals(10L, p.etaSeconds(1, 100, 10))
        assertEquals(9L, p.etaSeconds(10, 100, 10))
        assertEquals(0L, p.etaSeconds(100, 100, 1))
        assertNull(p.etaSeconds(100, -1, 1))
        assertNull(p.etaSeconds(100, 200, 0))
        assertNull(p.etaSeconds(-1, 200, 10))
    }
}
