package webtor.app

import org.junit.Assert.*
import org.junit.Test

class GlassRenderingTest {
    @Test fun api33GatingAndDefault() {
        assertFalse(GlassRendering.supported(32))
        assertTrue(GlassRendering.supported(33))
        assertEquals(GlassRendering.Classic, GlassRendering.parse("Advanced", 32))
        assertEquals(GlassRendering.Advanced, GlassRendering.parse("Advanced", 33))
        assertEquals(GlassRendering.Classic, GlassRendering.parse(null, 36))
        assertEquals(GlassRendering.Classic, GlassRendering.parse("bad", 36))
    }
    @Test fun invalidIntensityFallsBackAndClamps() {
        assertEquals(0.5f, Float.NaN.safeGlassLevel(0.5f), 0f)
        assertEquals(0f, (-0.2f).safeGlassLevel(0.5f), 0f)
        assertEquals(1f, 1.5f.safeGlassLevel(0.5f), 0f)
    }
    @Test fun levelsSanitizeIndependently() {
        val levels = GlassLevels(Float.NaN, 2f, -1f, Float.POSITIVE_INFINITY).sanitized()
        assertEquals(0.65f, levels.refraction, 0f)
        assertEquals(1f, levels.blur, 0f)
        assertEquals(0f, levels.reflection, 0f)
        assertEquals(0.50f, levels.transparency, 0f)
    }
}
