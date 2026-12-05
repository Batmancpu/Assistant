package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class MicrophoneRecoveryPolicyTest {
    @Test fun neverCompetesWithActiveRecordersOrCalls() {
        assertTrue(MicrophoneRecoveryPolicy.available(true, 0))
        assertFalse(MicrophoneRecoveryPolicy.available(false, 0))
        assertFalse(MicrophoneRecoveryPolicy.available(true, 1))
        assertFalse(MicrophoneRecoveryPolicy.available(true, Int.MAX_VALUE))
        assertFalse(MicrophoneRecoveryPolicy.available(true, -1))
    }

    @Test fun collisionsBackOffAndStableCaptureResetsDelay() {
        assertEquals(700L, MicrophoneRecoveryPolicy.nextDelay(350L, 100L))
        assertEquals(1400L, MicrophoneRecoveryPolicy.nextDelay(700L, 100L))
        assertEquals(8000L, MicrophoneRecoveryPolicy.nextDelay(7000L, 100L))
        assertEquals(350L, MicrophoneRecoveryPolicy.nextDelay(8000L, 5000L))
    }
}
