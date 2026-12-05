package com.mangoloads.siri

/** Conservative cross-app policy. Unknown recording count is treated as busy. */
internal object MicrophoneRecoveryPolicy {
    fun available(normalMode: Boolean, activeRecordings: Int): Boolean =
        normalMode && activeRecordings == 0

    /** Exponential backoff for repeated immediate collisions, reset after stable capture. */
    fun nextDelay(previous: Long, captureMillis: Long): Long =
        if (captureMillis >= 5_000L) 350L else (previous.coerceIn(350L, 8_000L) * 2).coerceAtMost(8_000L)
}
