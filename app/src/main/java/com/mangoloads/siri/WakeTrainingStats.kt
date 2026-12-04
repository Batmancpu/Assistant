package com.mangoloads.siri

/** Counts independent observations, never audio or recognized text. */
internal class WakeTrainingStats {
    var attempts = 0
        private set
    var samples = 0
        private set
    var positiveAttempts = 0
        private set
    var positiveHits = 0
        private set
    var negativeAttempts = 0
        private set
    var negativeHits = 0
        private set
    var asrMatches = 0
        private set
    var rejected = 0
        private set

    fun observe(positivePrompt: Boolean, wakeHit: Boolean, asrMatched: Boolean, accepted: Boolean) {
        attempts++
        if (positivePrompt) {
            positiveAttempts++
            if (wakeHit) positiveHits++
        } else {
            negativeAttempts++
            if (wakeHit) negativeHits++
        }
        if (asrMatched) asrMatches++
        if (accepted) samples++ else rejected++
    }

    val positiveMisses get() = positiveAttempts - positiveHits

    /** These are prompted attempts, not a calibrated accuracy statistic. */
    fun summary(): String =
        "Utterances $attempts; collected $samples; ASR matched $asrMatches; " +
            "positive-prompt wake hits $positiveHits/$positiveAttempts; misses $positiveMisses; " +
            "negative-prompt hits $negativeHits/$negativeAttempts; rejected $rejected"
}
