package webtor.app

import org.junit.Assert.*
import org.junit.Test

class PredictiveRamPolicyTest {
    private val mib = 1024L * 1024
    private val gib = 1024 * mib
    private fun sample(mode: PerformanceMode = PerformanceMode.Cinema4K,
        total: Long = 12 * gib, available: Long = 8 * gib, residents: Int = 1,
        players: Int = 1, low: Boolean = false, rate: Long = 0) =
        RamBudgetSample(total, available, 256 * mib, low, residents, players, mode, rate)

    @Test fun profileAndRateSetBoundedDemand() {
        assertEquals(128, predictiveRamBudget(sample(PerformanceMode.Balanced)).targetMiB)
        assertEquals(64, predictiveRamBudget(sample(PerformanceMode.BatterySaver)).targetMiB)
        assertEquals(384, predictiveRamBudget(sample()).targetMiB)
        assertEquals(512, predictiveRamBudget(sample(rate = 32 * mib)).targetMiB)
        assertEquals(16 * mib, estimatedMediaRate(16 * mib, 1000))
        assertEquals(0L, estimatedMediaRate(1000, 0))
    }
    @Test fun reservePressureAndResidentSharing() {
        val high = predictiveRamBudget(sample(rate = 32 * mib))
        val many = predictiveRamBudget(sample(residents = 8, rate = 32 * mib))
        assertTrue(many.targetMiB < high.targetMiB)
        assertEquals(RamBudget(64, true), predictiveRamBudget(sample(low = true)))
        assertEquals(RamBudget(64, true), predictiveRamBudget(sample(available = gib)))
        assertEquals(RamBudget(64, true), predictiveRamBudget(sample(total = 0, available = 0)))
    }
    @Test fun growthUsesSpacedSamplesAndOneStep() {
        val controller = PredictiveRamController()
        val s = sample(rate = 32 * mib)
        assertEquals(128, controller.choose(s, 128, 0))
        assertEquals(128, controller.choose(s, 128, 100))
        assertEquals(128, controller.choose(s, 128, AUTO_RAM_SAMPLE_MS))
        assertEquals(192, controller.choose(s, 128, AUTO_RAM_SAMPLE_MS * 2))
        assertEquals(64, controller.choose(s.copy(lowMemory = true), 192, AUTO_RAM_SAMPLE_MS * 2 + 1))
    }
    @Test fun newResidentAndProfileCapShrinkWithoutWaiting() {
        val controller = PredictiveRamController()
        val s = sample(rate = 32 * mib)
        assertEquals(512, controller.choose(s, 64, 0, initial = true))
        assertTrue(controller.choose(s.copy(residentTransfers = 8), 512, 1) < 512)
        assertEquals(128, controller.choose(s.copy(mode = PerformanceMode.Balanced), 512, 2))
    }
}
