package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class WakeTrainingStatsTest {
    @Test fun collectedSpeechIsNotMistakenForWakeDetection() {
        val stats = WakeTrainingStats()
        stats.observe(positivePrompt = true, wakeHit = false, asrMatched = true, accepted = true)
        assertEquals(1, stats.attempts)
        assertEquals(1, stats.samples)
        assertEquals(1, stats.asrMatches)
        assertEquals(0, stats.positiveHits)
        assertEquals(1, stats.positiveMisses)
    }

    @Test fun negativesAndRejectedUtterancesAreReportedSeparately() {
        val stats = WakeTrainingStats()
        stats.observe(true, true, false, true)
        stats.observe(false, true, true, true)
        stats.observe(false, false, false, false)
        assertEquals(3, stats.attempts)
        assertEquals(1, stats.positiveHits)
        assertEquals(1, stats.negativeHits)
        assertEquals(2, stats.negativeAttempts)
        assertEquals(2, stats.samples)
        assertEquals(1, stats.rejected)
        assertEquals(1, stats.asrMatches)
    }
}
