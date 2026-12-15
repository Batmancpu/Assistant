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

    @Test fun quickCheckOnlyPassesWhenBothWakeAndCommandMatch() {
        val passing = listOf(
            CheckAudioSampleResult(true, true, true),
            CheckAudioSampleResult(true, true, true)
        )
        assertTrue(scoreQuickCheck(passing).passed)
        assertFalse(scoreQuickCheck(passing.dropLast(1)).complete)
        assertFalse(scoreQuickCheck(listOf(passing.first(), CheckAudioSampleResult(true, false, true))).passed)
        assertFalse(scoreQuickCheck(listOf(passing.first(), CheckAudioSampleResult(true, true, false))).passed)
        assertFalse(scoreQuickCheck(listOf(CheckAudioSampleResult(false, true, true), passing.last())).passed)
    }
}
