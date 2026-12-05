package com.mangoloads.siri

/** The first direct wake trial is deliberately limited to reversible, non-communication actions. */
internal data class WakeTrialCommand(val kind: String, val value: Int) {
    fun valid(): Boolean = when (kind) {
        "timer" -> value in 1..3600
        "brightness" -> value in 10..100
        "brightness_up", "brightness_down" -> value == 0
        else -> false
    }

    companion object {
        /** Direct authority requires the full independently decoded wake phrase, not a clipped tail. */
        fun fullCommand(raw: String): String? {
            val text = raw.trim()
            val prefix = Regex("^hey\\s+friday(?:[,.:!?]+)?\\s+", RegexOption.IGNORE_CASE)
                .find(text) ?: return null
            return text.substring(prefix.range.last + 1).trim().takeIf { it.isNotEmpty() }
        }

        /** A completed isolated wake must be exact; no aliases confer action authority. */
        fun isWakeOnly(raw: String): Boolean =
            Regex("^hey\\s+friday[,.!?;:]*$", RegexOption.IGNORE_CASE).matches(raw.trim())

        fun trialText(raw: String, personalOnly: Boolean, verifiedIsolatedWake: Boolean): String =
            if (personalOnly || verifiedIsolatedWake) raw else fullCommand(raw) ?: WakeTail.command(raw)

        fun directAfterWake(raw: String, parsed: NativeCommand, personalOnly: Boolean,
                            verifiedIsolatedWake: Boolean): WakeTrialCommand? =
            if (personalOnly || (!verifiedIsolatedWake && fullCommand(raw) == null)) null else from(parsed)

        fun from(command: NativeCommand): WakeTrialCommand? = when (command) {
            is NativeCommand.Timer -> WakeTrialCommand("timer", command.seconds)
            is NativeCommand.Device -> when (command.control) {
                DeviceControl.BRIGHTNESS -> WakeTrialCommand("brightness", command.amount)
                DeviceControl.BRIGHTNESS_UP -> WakeTrialCommand("brightness_up", 0)
                DeviceControl.BRIGHTNESS_DOWN -> WakeTrialCommand("brightness_down", 0)
                else -> null
            }
            else -> null
        }?.takeIf { it.valid() }

        fun fresh(issuedAt: Long, now: Long, previous: Long) =
            issuedAt > previous && issuedAt > 0 && now >= issuedAt && now - issuedAt <= 3_000L
    }
}
