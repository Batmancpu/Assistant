package com.mangoloads.siri

/** Only live permission/model checks can advance a step automatically. A skip is an explicit user action. */
internal object SetupFlow {
    /** Manual speech needs only the ASR pack and microphone grant; wake and setup extras are optional. */
    fun manualCommandReady(speechModelReady: Boolean, microphoneGranted: Boolean) = speechModelReady && microphoneGranted

    fun advance(current: Int, satisfied: Set<Int>): Int {
        var step = current.coerceIn(0, 9)
        while (step < 9 && step in satisfied) step++
        return step
    }

    /** Permission continuations are local to this Activity and expire; no persisted capture authority. */
    fun fresh(action: Int, grantedAt: Long, now: Long): Boolean =
        action in setOf(106, 108, 109, 110, 111, 112) && grantedAt > 0L &&
            now >= grantedAt && now - grantedAt <= 90_000L
}
