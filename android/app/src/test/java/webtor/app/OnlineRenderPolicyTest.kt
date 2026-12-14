package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineRenderPolicyTest {
    @Test fun optionalTunneling() {
        assertTrue(OnlineRenderPolicy.requestTunneling(true, false, false, 1f))
        assertFalse(OnlineRenderPolicy.requestTunneling(false, false, false, 1f))
        assertFalse(OnlineRenderPolicy.requestTunneling(true, true, false, 1f))
        assertFalse(OnlineRenderPolicy.requestTunneling(true, false, true, 1f))
        assertFalse(OnlineRenderPolicy.requestTunneling(true, false, false, 1.5f))
    }
    @Test fun audioModeRequiresAllConditions() {
        val flags = listOf(true,true,false,false,true,true,false,false)
        fun decide(f: List<Boolean>) = OnlineRenderPolicy.useSeparateAudio(f[0],f[1],f[2],f[3],f[4],f[5],f[6],f[7])
        assertTrue(decide(flags))
        for (i in flags.indices) assertFalse(decide(flags.mapIndexed { index, v -> if (index == i) !v else v }))
    }
    @Test fun fpsIsAWindowedRendererCountNotDisplayFps() {
        val p = OnlineRenderPolicy
        assertEquals(24.0, p.outputFps(100,124,1000,true,true)!!, 0.01)
        assertNull(p.outputFps(null,124,1000,true,true))
        assertNull(p.outputFps(124,100,1000,true,true))
        assertNull(p.outputFps(100,124,1000,false,true))
        assertNull(p.outputFps(100,124,1000,true,false))
        assertNull(p.outputFps(100,124,5000,true,true))
    }
}
