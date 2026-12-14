package com.mangoloads.siri

import java.util.Locale

/** Accepts only acoustic-final, stable candidates. Partial preparation cannot dispatch. */
internal class SemanticEndpointer {
    private var quietMillis = 0
    private var stableMillis = 0
    private var partial = ""
    private var candidate: NativeCommand? = null
    private var noiseFloor = 0.003

    fun frame(peak: Float) {
        quietMillis = if (peak < 0.012f) (quietMillis + 20).coerceAtMost(3000) else 0
    }

    /** Use energy across the complete PCM frame instead of a single noisy sample.
     * Native endpoint and stable final semantics remain independently mandatory. */
    fun frame(samples: FloatArray) {
        if (samples.size != 320 || samples.any { !it.isFinite() }) { quietMillis = 0; return }
        var sum = 0.0
        var squares = 0.0
        for (v in samples) { sum += v; squares += v * v }
        val mean = sum / samples.size
        val rms = kotlin.math.sqrt((squares / samples.size - mean * mean).coerceAtLeast(0.0))
        val quiet = rms < (noiseFloor * 2.5).coerceIn(0.004, 0.012)
        if (quiet) noiseFloor = (noiseFloor * 0.98 + rms * 0.02).coerceIn(0.0015, 0.0048)
        quietMillis = if (quiet) (quietMillis + 20).coerceAtMost(3000) else 0
    }

    fun stableQuietEndpoint(nativeEndpoint: Boolean, minimumMillis: Int): Boolean =
        nativeEndpoint && stableMillis >= 100 && quietMillis >= minimumMillis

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
                if (Regex("^(?:set (?:a )?timer for|start (?:a )?timer for|timer for)(?: |$)").containsMatchIn(partial) || partial.startsWith("set an alarm for") ||
                    partial.startsWith("remind me") || partial.startsWith("calculate") || partial.endsWith(" actually")) return false
                600
            }
            is NativeCommand.Device -> {
                val device = candidate as NativeCommand.Device
                if (device.amount == 0 && device.control in setOf(DeviceControl.VOLUME_UP, DeviceControl.VOLUME_DOWN,
                        DeviceControl.BRIGHTNESS_UP, DeviceControl.BRIGHTNESS_DOWN)) 700 else 240
            }
            else -> 240
        }
        return quietMillis >= minimum
    }
}
