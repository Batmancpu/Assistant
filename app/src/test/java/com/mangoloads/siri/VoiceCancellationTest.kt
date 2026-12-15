package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class VoiceCancellationTest {
    @Test fun acceptsOnlyStandaloneCancellation() {
        listOf("cancel", "never mind", "stop", "Hey Friday cancel.").forEach { assertTrue(VoiceCancellation.matches(it)) }
        listOf("yes", "send", "don't cancel", "cancel and send", "cancel the timer", "stopping").forEach {
            assertFalse(VoiceCancellation.matches(it))
        }
    }

    @Test fun cancelRecorderRequiresCurrentUnlockedAuthorizedReview() {
        assertTrue(VoiceCancelEligibility.allowed(true, true, true, true, true, true, true))
        for (missing in 0..6) {
            val state = BooleanArray(7) { it != missing }
            assertFalse(VoiceCancelEligibility.allowed(
                state[0], state[1], state[2], state[3], state[4], state[5], state[6]))
        }
    }
}
