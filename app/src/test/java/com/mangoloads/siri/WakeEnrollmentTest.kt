package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class WakeEnrollmentTest {
    @Test fun retriesPoorPracticeAndCountsHeldOutPositivesAndNegatives() {
        val trial = WakeEnrollment()
        assertFalse(trial.record(true, false))
        assertFalse(trial.record(false, true))
        repeat(20) { assertTrue(trial.record(true, true)) }
        repeat(4) { assertTrue(trial.record(true, true)) }
        assertTrue(trial.record(false, true))
        assertTrue(trial.negative)
        repeat(4) { assertTrue(trial.record(false, true)) }
        assertTrue(trial.record(true, true))
        assertEquals(8, trial.heldOutSuccesses)
        assertTrue(trial.complete)
        assertFalse(trial.record(true, true))
    }
}
