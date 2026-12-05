package com.mangoloads.siri

import java.util.Locale

/** Training labels come from the requested prompt, never from a guessed transcript. */
internal object WakePracticeAcceptance {
    private val negatives = listOf("friday", "hey blue", "hey dexter", "good friday", "hey play music")
    private fun normalize(value: String) = value.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Explicit prompt supplies the label. A recognizer miss must not exclude a trial.
     * A clearly repeated wake phrase is not a single utterance. No execution authority. */
    fun collect(index: Int, recognized: String, quality: Boolean): Boolean =
        quality && index in 0..29 && Regex("\\bhey friday\\b").findAll(normalize(recognized)).count() <= 1

    fun matches(index: Int, recognized: String, keywordDetected: Boolean): Boolean {
        if (index !in 0..29) return false
        val text = normalize(recognized)
        if (index >= 25) return text == negatives[index - 25]
        val occurrences = Regex("\\bhey friday\\b").findAll(text).count()
        if (occurrences > 1) return false // one labeled utterance per trial
        val expected = if (index in 15..19) text == "hey friday" || text.startsWith("hey friday ")
            else text == "hey friday"
        // ASR can collect a correctly spoken sample even if KWS missed it. The
        // miss remains a miss in the calibration scores, never a detection.
        return expected || keywordDetected
    }
}
