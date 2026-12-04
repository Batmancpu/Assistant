package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class WakeCalibrationTest {
    @Test fun requiresIndependentImprovementWithoutFalsePositives() {
        val trial = WakeCalibration()
        assertFalse(trial.record(listOf(true, true, false), false))
        repeat(20) { trial.record(listOf(true, true, false), true) }
        assertNull(trial.eligibleThreshold())
        repeat(4) { trial.record(listOf(true, true, false), true) }
        trial.record(listOf(true, false, false), true)
        repeat(5) { trial.record(listOf(false, false, false), true) }
        assertEquals(0.20f, trial.eligibleThreshold()!!, 0.001f)
    }

    @Test fun rejectingNewFalsePositiveOverridesPositiveGain() {
        val trial = WakeCalibration()
        repeat(20) { trial.record(listOf(true, true, false), true) }
        repeat(5) { trial.record(listOf(true, false, false), true) }
        trial.record(listOf(true, false, false), true)
        repeat(4) { trial.record(listOf(false, false, false), true) }
        assertNull(trial.eligibleThreshold())
    }
}
