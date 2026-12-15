package com.mangoloads.siri

/** The first direct wake trial is deliberately limited to reversible, non-communication actions. */
internal data class WakeTrialCommand(val kind: String, val value: Int) {
    fun valid(): Boolean = when (kind) {
        "timer" -> value in 1..3600
        "brightness" -> value in 10..100
        "brightness_up", "brightness_down" -> value == 0
        else -> false
    }

    fun reviewLabel(): String = when (kind) {
        "timer" -> "Start a timer for $value seconds"
        "brightness" -> "Set brightness to $value%"
        "brightness_up" -> "Increase brightness"
        "brightness_down" -> "Decrease brightness"
        else -> "Unsupported command"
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
            if (personalOnly || verifiedIsolatedWake) raw else fullCommand(raw) ?: WakeDispatchPolicy.reviewTail(raw)

        fun directAfterWake(raw: String, parsed: NativeCommand, personalOnly: Boolean,
                            verifiedIsolatedWake: Boolean): WakeTrialCommand? =
            if (personalOnly || (!verifiedIsolatedWake && fullCommand(raw) == null)) null else from(parsed)

        fun from(command: NativeCommand): WakeTrialCommand? = when (command) {
            is NativeCommand.Timer -> WakeTrialCommand("timer", command.seconds)
            is NativeCommand.Device -> when (command.control) {
                DeviceControl.BRIGHTNESS -> WakeTrialCommand("brightness", command.amount)
                DeviceControl.BRIGHTNESS_UP -> if (command.amount != 0) null else WakeTrialCommand("brightness_up", 0)
                DeviceControl.BRIGHTNESS_DOWN -> if (command.amount != 0) null else WakeTrialCommand("brightness_down", 0)
                else -> null
            }
            else -> null
        }?.takeIf { it.valid() }

        fun fresh(issuedAt: Long, now: Long, previous: Long) =
            issuedAt > previous && issuedAt > 0 && now >= issuedAt && now - issuedAt <= 3_000L
    }
}

/** KWS/ASR evidence is separate from command execution policy. No transcript crosses IPC. */
internal enum class WakeCommandOrigin { NATIVE_VERIFIED, PERSONAL, REVIEW_ONLY }

internal object WakeDispatchPolicy {
    /** Media output may contain a film or another voice, so it cannot auto-authorize a command. */
    fun automaticAuthorityAllowed(mediaActive: Boolean): Boolean = !mediaActive

    fun automatic(origin: WakeCommandOrigin, directEnabled: Boolean, personalEnabled: Boolean): Boolean =
        directEnabled && when (origin) {
            WakeCommandOrigin.NATIVE_VERIFIED -> true
            WakeCommandOrigin.PERSONAL -> personalEnabled
            WakeCommandOrigin.REVIEW_ONLY -> false
        }

    fun reviewFresh(issued: Long, now: Long): Boolean = issued > 0 && now >= issued && now - issued <= 20_000L

    /** A real native KWS hit permits a bounded suffix search for review only, not direct execution. */
    fun reviewTail(raw: String): String {
        val known = WakeTail.command(raw)
        if (NativeCommandParser.parse(known) != null) return known
        val words = raw.trim().split(Regex("\\s+"))
        if (words.size < 2 || words.size > 24) return known
        val candidates = (1..minOf(4, words.lastIndex)).mapNotNull { n ->
            val prefix = words.take(n).joinToString(" ").trimEnd(',', '.', '!', '?')
            val tail = words.drop(n).joinToString(" ")
            if (canRetryAfterWake(prefix)) NativeCommandParser.parse(tail)?.let { it to tail } else null
        }
        return if (candidates.map { it.first }.distinct().size == 1) candidates.first().second else known
    }

    /** A mis-transcribed isolated wake can request another command utterance,
     * but never grants automatic execution on that fallback path. */
    fun canRetryAfterWake(raw: String): Boolean {
        val text = raw.trim()
        if (text.length > 48 || text.split(Regex("\\s+")).size > 4) return false
        if (NativeCommandParser.parse(text) != null) return false
        return !Regex("(?i)\\b(?:no|not|never|don't|dont|cancel|timer|alarm|remind|brightness|open|launch|call|message|send|play|pause|set|increase|decrease|lower|turn|calculate)\\b").containsMatchIn(text)
    }
}
