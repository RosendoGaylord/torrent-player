package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineFullscreenGesturesTest {
    @Test fun zonesAndDirection() {
        val p = OnlineFullscreenGestures
        assertEquals(OnlineFullscreenGesture.BRIGHTNESS, p.classify(0f, -20f, 80f, 300f, 12f))
        assertEquals(OnlineFullscreenGesture.SCREEN, p.classify(0f, -20f, 150f, 300f, 12f))
        assertEquals(OnlineFullscreenGesture.VOLUME, p.classify(0f, 20f, 250f, 300f, 12f))
        assertEquals(OnlineFullscreenGesture.SEEK, p.classify(40f, 3f, 150f, 300f, 12f))
        assertEquals(OnlineFullscreenGesture.NONE, p.classify(20f, 20f, 150f, 300f, 12f))
        assertEquals(OnlineFullscreenGesture.NONE, p.classify(0f, 5f, 150f, 300f, 12f))
        assertTrue(p.shouldToggle(false, 0f, -60f, 48f))
        assertTrue(p.shouldToggle(true, 0f, 60f, 48f))
        assertFalse(p.shouldToggle(false, 0f, 60f, 48f))
        assertFalse(p.shouldToggle(true, 0f, -60f, 48f))
        assertFalse(p.shouldToggle(true, 0f, 40f, 48f))
        assertFalse(p.shouldToggle(true, 60f, 60f, 48f))
    }

    @Test fun fitCycles() {
        val p = OnlineFullscreenGestures
        assertEquals(1, p.nextFit(0))
        assertEquals(2, p.nextFit(1))
        assertEquals(0, p.nextFit(2))
        assertEquals(0, p.nextFit(-1))
    }
}
