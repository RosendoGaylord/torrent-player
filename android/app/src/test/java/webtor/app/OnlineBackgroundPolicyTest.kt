package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineBackgroundPolicyTest {
    private val mib = 1_048_576L
    @Test fun bufferThresholdsAreBounded() {
        val p = OnlineBackgroundPolicy
        assertEquals(60_000, p.BUFFER_MS)
        assertEquals((128 * mib).toInt(), p.targetBytes(256 * mib, 4096 * mib))
        assertEquals((192 * mib).toInt(), p.targetBytes(512 * mib, 4096 * mib))
        assertEquals((32 * mib).toInt(), p.targetBytes(512 * mib, 256 * mib))
        assertEquals((16 * mib).toInt(), p.targetBytes(32 * mib, 8 * mib))
        assertEquals((64 * mib).toInt(), p.targetBytes(192 * mib, 0L))
    }
    @Test fun pausedRetentionAndForegroundServiceAreSeparate() {
        val p = OnlineBackgroundPolicy
        assertFalse(p.keepPlaying(false, true, true))
        assertFalse(p.keepPlaying(true, false, false))
        assertTrue(p.keepPlaying(true, false, true))
        assertTrue(p.keepPlaying(true, true, false))
        assertFalse(p.evict(true, false, 120_000, true))
        assertFalse(p.evict(false, true, 120_000, true))
        assertFalse(p.evict(false, false, 119_999, false))
        assertTrue(p.evict(false, false, 120_000, false))
        assertTrue(p.evict(false, false, 0, true))
    }
}
