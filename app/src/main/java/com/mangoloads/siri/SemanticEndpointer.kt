package com.mangoloads.siri

import java.util.Locale

/** Accepts only acoustic-final, stable candidates. Partial preparation cannot dispatch. */
internal class SemanticEndpointer {
    private var quietMillis = 0
    private var stableMillis = 0
    private var partial = ""
    private var candidate: NativeCommand? = null

    fun frame(peak: Float) {
        quietMillis = if (peak < 0.012f) (quietMillis + 20).coerceAtMost(3000) else 0
    }

    fun prepare(text: String, intervalMillis: Int) {
        val normalized = text.trim().lowercase(Locale.ROOT)
        if (normalized == partial) {
            stableMillis = (stableMillis + intervalMillis).coerceAtMost(3000)
            return
        }
        partial = normalized
        stableMillis = 0
        candidate = NativeCommandParser.parse(normalized)
    }

    /** Strict final equality is required for the limited hands-free trial. */
    fun stableFinal(text: String, nativeEndpoint: Boolean): NativeCommand? {
        val normalized = text.trim().lowercase(Locale.ROOT)
        if (normalized != partial || !mayFinish(nativeEndpoint)) return null
        return candidate?.takeIf { it == NativeCommandParser.parse(normalized) }
    }

    /** Diagnostic decision only: no transcript or command payload. */
    fun traceValues(nativeEndpoint: Boolean): LongArray = longArrayOf(
        nativeEndpoint.bit(), quietMillis.toLong(), stableMillis.toLong(), partial.isNotBlank().bit(),
        (candidate != null).bit(), when {
            !nativeEndpoint -> 0L
            stableMillis < 100 -> 1L
            mayFinish(true) -> 4L
            candidate == null -> 2L
            else -> 3L
        })
    fun mayFinish(nativeEndpoint: Boolean): Boolean {
        if (!nativeEndpoint || stableMillis < 100) return false
        val minimum = when (candidate) {
            is NativeCommand.Cancel -> 180
            is NativeCommand.Timer, is NativeCommand.Alarm, is NativeCommand.Calculation -> 320
            is NativeCommand.Communication, is NativeCommand.ReminderDraft -> 600
            null -> {
                if (partial.startsWith("set a timer for") || partial.startsWith("set an alarm for") ||
                    partial.startsWith("remind me") || partial.startsWith("calculate") || partial.endsWith(" actually")) return false
                600
            }
            else -> 240
        }
        return quietMillis >= minimum
    }
}
