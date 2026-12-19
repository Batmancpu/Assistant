package com.mangoloads.siri

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CoreEvaluationTest {
    @Test fun smokeCheckIsReproducibleAndNeverCountsIncompleteAsCorrect() {
        val check = CoreEvaluation(Random(7))
        val again = CoreEvaluation(Random(7))
        assertEquals(24, check.size)
        assertEquals(check.current, again.current)
        repeat(check.size) {
            assertNotNull(check.current)
            check.record(false, null)
        }
        assertNull(check.current)
        assertEquals("Positive exact: 0/0\nNegative false accepts: 0/0\nIncomplete: 24", check.summary())
    }

    @Test fun onlyStableExactMatchesCountAndNegativesDetectAnyInstruction() {
        val gate = AudioGate().apply { enable(true) }
        val token = gate.activate()!!
        val check = CoreEvaluation(Random(4))
        var expected = 0
        while (check.current != null) {
            val trial = check.current!!
            val instruction = trial.expected ?: NativeCommand.Timer(600)
            val preview = RecognitionPreview(token, PreviewCommand.NATIVE_HANDOFF,
                RecognitionEvidence.STABLE_ACOUSTIC_FINAL, instruction)
            if (trial.expected != null) expected++
            check.record(true, preview)
        }
        assertEquals("Positive exact: $expected/$expected\nNegative false accepts: 4/4\nIncomplete: 0", check.summary())
    }
}
