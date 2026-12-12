package webtor.app

import org.junit.Assert.*
import org.junit.Test

class PerformanceModeTest {
    @Test fun balancedKeepsBaseline() {
        assertEquals(PerformanceMode.Network(30, false), PerformanceMode.Balanced.network(30, false, 0))
        assertEquals(PerformanceMode.Network(80, true), PerformanceMode.Balanced.network(80, true, 2))
    }
    @Test fun thermalOnlyRestrictsExtraDiscoveryAtSevere() {
        assertEquals(PerformanceMode.Network(80, false), PerformanceMode.Turbo.network(30, false, 3))
        assertEquals(PerformanceMode.Network(20, false), PerformanceMode.Turbo.network(30, false, 4))
        assertEquals(PerformanceMode.Network(80, true), PerformanceMode.Turbo.network(30, false, 0))
    }
    @Test fun turboPreservesGhostPro() {
        assertEquals(PerformanceMode.Network(80, false), PerformanceMode.Turbo.network(30, false, 0, true))
    }
    @Test fun fallbackAndProfiles() {
        assertEquals(PerformanceMode.Balanced, PerformanceMode.parse("unknown"))
        assertTrue(PerformanceMode.Cinema4K.forwardMiB > PerformanceMode.Balanced.forwardMiB)
        assertTrue(PerformanceMode.BatterySaver.network(80, true, 0).dialRate < 80)
    }
}
