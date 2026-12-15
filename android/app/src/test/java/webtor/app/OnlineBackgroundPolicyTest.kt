package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineBackgroundPolicyTest {
    private val mib = 1_048_576L
    @Test fun standardTrackAllocationUnlessConstrained() {
        val p = OnlineBackgroundPolicy
        assertEquals(50_000, p.BUFFER_MS)
        assertNull(p.constrainedTargetBytes(256 * mib, 4096 * mib, false))
        assertNull(p.constrainedTargetBytes(512 * mib, 4096 * mib, false))
        assertNull(p.constrainedTargetBytes(192 * mib, 0L, false))
        assertEquals((32 * mib).toInt(), p.constrainedTargetBytes(512 * mib, 256 * mib, false))
        assertEquals((8 * mib).toInt(), p.constrainedTargetBytes(32 * mib, 8 * mib, true))
        assertEquals((48 * mib).toInt(), p.constrainedTargetBytes(128 * mib, 4096 * mib, false))
        assertEquals((48 * mib).toInt(), p.constrainedTargetBytes(512 * mib, 4096 * mib, true))
    }
    @Test fun disableVideoOnlyForHiddenAudioCapableBackgroundPlayback() {
        val p = OnlineBackgroundPolicy
        assertTrue(p.disableVideo(false, true, true))
        assertFalse(p.disableVideo(true, true, true))
        assertFalse(p.disableVideo(false, false, true))
        assertFalse(p.disableVideo(false, true, false))
    }
    @Test fun finishingWatchPageRetainsOnlyAuthorizedBackgroundService() {
        val p = OnlineBackgroundPolicy
        assertFalse(p.keepAfterDetach(false, false, false))
        assertFalse(p.keepAfterDetach(false, true, true))
        assertFalse(p.keepAfterDetach(true, false, false))
        assertTrue(p.keepAfterDetach(true, true, false))
        assertTrue(p.keepAfterDetach(true, false, true))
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
