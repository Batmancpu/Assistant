package com.mangoloads.siri

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckAudioPolicyTest {
    @Test fun quickSpokenCommandCheckUsesWakeAndSpeechEngines() {
        assertTrue(CheckAudioPolicy.includesWakeDetector(4))
        assertTrue(CheckAudioPolicy.includesWakeDetector(2))
        assertFalse(CheckAudioPolicy.includesWakeDetector(1))
        assertFalse(CheckAudioPolicy.includesWakeDetector(3))
        assertEquals(listOf("Hey Friday pause", "Hey Friday play"), CheckAudioPolicy.quickPhrases)
    }
}
