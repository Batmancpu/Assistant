package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin
import kotlin.math.PI

class PersonalWakeTrialTest {
    private fun phrase(frequencies: List<Int>, repetitions: Int = 4): List<FloatArray> =
        frequencies.flatMap { hz ->
            List(repetitions) {
                PersonalWakeTrial.feature(FloatArray(320) { i ->
                    (0.1 * sin(2 * PI * hz * i / 16000)).toFloat()
                })
            }
        }

    @Test fun separatesSyntheticSpectralSequencesAndToleratesTempo() {
        val reference = phrase(listOf(400, 850, 1500, 2600))
        val same = phrase(listOf(400, 850, 1500, 2600), 5)
        val different = phrase(listOf(2600, 1500, 850, 400))
        assertTrue(PersonalWakeTrial.distance(reference, same) < PersonalWakeTrial.distance(reference, different))
    }

    @Test fun independentPositiveAndNegativeTrialsDoNotRefit() {
        val positive = phrase(listOf(400, 850, 1500, 2600))
        val negative = phrase(listOf(2600, 1500, 850, 400))
        PersonalWakeTrial().use { trial ->
            repeat(15) { trial.observe(it, positive) }
            repeat(5) { trial.observe(20 + it, positive) }
            repeat(5) { trial.observe(25 + it, negative) }
            assertTrue(trial.summary().contains("held-out hits 5/5; false hits 0/5"))
            assertTrue(trial.summary().contains("foreground gate passed (not enabled)"))
        }
    }

    @Test fun onlyPerfectIndependentGateExportsAndProfileRoundTrips() {
        val positive = phrase(listOf(400, 850, 1500, 2600))
        val negative = phrase(listOf(2600, 1500, 850, 400))
        PersonalWakeTrial().use { trial ->
            repeat(15) { trial.observe(it, positive) }
            repeat(5) { trial.observe(20 + it, positive) }
            repeat(5) { trial.observe(25 + it, negative) }
            trial.validatedProfile()!!.use { profile ->
                val bytes = profile.encode()
                PersonalWakeProfile.decode(bytes).use {
                    assertTrue(it.matches(positive))
                    assertFalse(it.matches(negative))
                    val detector = PersonalWakeDetector(it)
                    var hits = 0
                    for (hz in listOf(400, 850, 1500, 2600)) repeat(4) {
                        if (detector.accept(FloatArray(320) { i -> (0.1 * sin(2 * PI * hz * i / 16000)).toFloat() })) hits++
                    }
                    repeat(25) { if (detector.accept(FloatArray(320))) hits++ }
                    assertEquals(1, hits)
                    detector.close()
                }
                try { PersonalWakeProfile.decode(bytes.copyOf(bytes.size - 1)); fail("truncated profile") }
                catch (_: IllegalArgumentException) { }
                bytes.fill(0)
            }
        }
    }

    @Test fun unavailableOrConfusableNegativesNeverPass() {
        val positive = phrase(listOf(400, 850, 1500, 2600))
        PersonalWakeTrial().use { trial ->
            repeat(15) { trial.observe(it, positive) }
            repeat(5) { trial.observe(20 + it, positive) }
            repeat(5) { trial.observe(25 + it, positive) }
            assertTrue(trial.summary().contains("foreground gate not passed"))
            assertNull(trial.validatedProfile())
        }
        PersonalWakeTrial().use { trial ->
            repeat(15) { trial.observe(it, emptyList()) }
            repeat(5) { trial.observe(20 + it, positive) }
            repeat(5) { trial.observe(25 + it, emptyList()) }
            assertTrue(trial.summary().contains("unavailable 10"))
            assertTrue(trial.summary().contains("foreground gate not passed"))
        }
    }

    @Test fun versionedProfileMigrationFailsClosedWithoutChangingCandidateBytes() {
        val positive = phrase(listOf(400, 850, 1500, 2600))
        PersonalWakeTrial().use { trial ->
            repeat(15) { trial.observe(it, positive) }
            repeat(5) { trial.observe(20 + it, positive) }
            repeat(5) { trial.observe(25 + it, phrase(listOf(2600, 1500, 850, 400))) }
            val profile = trial.validatedProfile()!!
            profile.use {
                val encoded = it.encode()
                val unknownVersion = encoded.copyOf().also { bytes -> bytes[3] = 2 }
                try { PersonalWakeProfile.decode(unknownVersion); fail("unknown profile version must fail closed") }
                catch (_: IllegalArgumentException) { }
                assertTrue(it.matches(positive))
                assertEquals(1, java.nio.ByteBuffer.wrap(encoded).int)
                encoded.fill(0)
                unknownVersion.fill(0)
            }
        }
    }
}
