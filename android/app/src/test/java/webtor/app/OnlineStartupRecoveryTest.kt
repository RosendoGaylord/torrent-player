package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineStartupRecoveryTest {
    @Test fun stalledStartupRequiresEightSecondsWithoutProgress() {
        val d = OnlineStartupRecovery()
        assertFalse(d.shouldReopen(0, 3500, 3600, true))
        assertFalse(d.shouldReopen(7999, 3500, 3600, true))
        assertTrue(d.shouldReopen(8000, 3500, 3600, true))
    }

    @Test fun zeroPositionStartupRequiresLongerStall() {
        val d = OnlineStartupRecovery()
        assertFalse(d.shouldReopen(0, 0, 0, true))
        assertFalse(d.shouldReopen(14_999, 0, 0, true))
        assertTrue(d.shouldReopen(15_000, 0, 0, true))
    }

    @Test fun progressPauseAndLaterPlaybackResetDetector() {
        val d = OnlineStartupRecovery()
        assertFalse(d.shouldReopen(0, 3500, 3600, true))
        assertFalse(d.shouldReopen(7999, 3500, 3850, true))
        assertFalse(d.shouldReopen(8000, 3500, 3850, true))
        assertTrue(d.shouldReopen(15999, 3500, 3850, true))
        assertFalse(d.shouldReopen(16000, 3500, 3850, false))
        assertFalse(d.shouldReopen(26000, 3500, 3850, true))
        assertFalse(d.shouldReopen(35000, 13000, 14000, true))
        assertFalse(d.shouldReopen(44000, 0, 1000, true))
    }
}
