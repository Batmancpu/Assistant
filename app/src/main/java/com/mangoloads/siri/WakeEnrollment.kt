package com.mangoloads.siri

internal class WakeEnrollment {
    private val prompts = listOf(
        "Say Hey Friday normally", "Say Hey Friday quickly", "Say Hey Friday softly",
        "Say Hey Friday followed immediately by a command"
    )
    private val negatives = listOf("Friday", "Hey Blue", "Hey Dexter", "Good Friday", "Hey, play music")
    private var step = 0
    var heldOutSuccesses = 0
        private set
    val complete: Boolean get() = step >= 30
    val instruction: String get() = when (step) {
        in 0..19 -> "${step + 1}/20: ${prompts[step / 5]}"
        in 20..24 -> "Held-out ${step - 19}/10: Say Hey Friday naturally"
        in 25..29 -> "Held-out ${step - 19}/10: Say ${negatives[step - 25]}"
        else -> "Held-out matches: $heldOutSuccesses/10"
    }
    val negative: Boolean get() = step in 25..29

    /** Enrollment is a test. It never unlocks an execution or background capability. */
    fun record(detected: Boolean, usableAudio: Boolean): Boolean {
        if (complete || !usableAudio || step < 20 && !detected) return false
        if (step >= 20 && detected != negative) heldOutSuccesses++
        step++
        return true
    }
}
