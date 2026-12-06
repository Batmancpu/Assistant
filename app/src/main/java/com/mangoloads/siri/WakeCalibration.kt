package com.mangoloads.siri

internal object WakeThresholds {
    const val BASELINE = 0.25f
    val candidates = listOf(0.20f, BASELINE, 0.30f)
    const val REVISION = "gigaspeech-kws-en-3.3m-20240101-v1"
}

internal class WakeCalibration(currentThreshold: Float = WakeThresholds.BASELINE) {
    val currentIndex = WakeThresholds.candidates.indexOf(currentThreshold).takeIf { it >= 0 } ?: 1
    private val practice = intArrayOf(0, 0, 0)
    private val positives = intArrayOf(0, 0, 0)
    private val falsePositives = intArrayOf(0, 0, 0)
    var index = 0
        private set
    val finished get() = index == 30
    val prompt: String get() = when (index) {
        in 0..4 -> "Say Hey Friday normally"
        in 5..9 -> "Say Hey Friday quickly"
        in 10..14 -> "Say Hey Friday softly"
        in 15..19 -> "Say Hey Friday followed immediately by a command"
        in 20..24 -> "Say Hey Friday naturally for a held-out trial"
        in 25..29 -> listOf("Say Friday", "Say Hey Blue", "Say Hey Dexter", "Say Good Friday", "Say Hey, play music")[index - 25]
        else -> "Calibration complete"
    }

    fun record(matches: List<Boolean>, usable: Boolean): Boolean {
        if (!usable || finished || matches.size != practice.size) return false
        val totals = when (index) {
            in 0..19 -> practice
            in 20..24 -> positives
            else -> falsePositives
        }
        matches.forEachIndexed { i, hit -> if (hit) totals[i]++ }
        index++
        return true
    }

    fun validated(threshold: Float): Boolean {
        val i = WakeThresholds.candidates.indexOf(threshold)
        return finished && i >= 0 && positives[i] >= 4 && falsePositives[i] == 0
    }

    fun eligibleThreshold(): Float? {
        if (!finished) return null
        val chosen = WakeThresholds.candidates.indices.filter { i ->
            i != currentIndex && practice[i] >= practice[currentIndex] && positives[i] >= 4 &&
                falsePositives[i] == 0 && positives[i] >= positives[currentIndex] &&
                falsePositives[i] <= falsePositives[currentIndex] &&
                (positives[i] > positives[currentIndex] || falsePositives[i] < falsePositives[currentIndex])
        }.maxWithOrNull(compareBy<Int> { positives[it] }.thenBy { practice[it] }.thenBy { WakeThresholds.candidates[it] })
        return chosen?.let { WakeThresholds.candidates[it] }
    }
}
