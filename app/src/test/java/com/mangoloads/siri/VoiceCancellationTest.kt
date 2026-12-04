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
}
