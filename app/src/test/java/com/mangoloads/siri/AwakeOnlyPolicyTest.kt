package com.mangoloads.siri
import org.junit.Assert.*
import org.junit.Test
class AwakeOnlyPolicyTest {
    @Test fun captureOnlyWhenInteractiveAndFullyUnlocked() {
        for (screen in listOf(false, true)) for (device in listOf(false, true)) for (keyguard in listOf(false, true))
            assertEquals(screen && !device && !keyguard, WakeLifecycle.allowed(screen, device, keyguard))
    }
    @Test fun validAlternativeNotHiddenByInvalidHighestPractice() {
        val run = WakeCalibration(0.25f)
        repeat(20) { i -> run.record(listOf(true, i < 10, i < 18), true) }
        repeat(5) { i -> run.record(listOf(true, i < 3, true), true) }
        repeat(5) { i -> run.record(listOf(i == 0, false, false), true) }
        assertEquals(0.30f, run.eligibleThreshold())
        assertTrue(run.validated(0.30f))
        assertFalse(run.validated(0.20f))
    }
}
