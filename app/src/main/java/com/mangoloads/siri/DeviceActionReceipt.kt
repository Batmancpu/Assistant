package com.mangoloads.siri

/** Machine-readable outcome; presentation text never determines whether an action succeeded. */
internal enum class DeviceActionState { VERIFIED, REQUESTED, REJECTED, UNAVAILABLE, UNCERTAIN }

internal data class DeviceActionReceipt(
    val state: DeviceActionState,
    val detail: String,
    val observedValue: Int? = null
) {
    val completed: Boolean get() = state == DeviceActionState.VERIFIED
    val handedOff: Boolean get() = state == DeviceActionState.REQUESTED
}

/** A system/app handoff is never represented as completed action execution. */
internal enum class HandoffState { STARTED, UNAVAILABLE, DENIED, FAILED }
internal data class CommandHandoffReceipt(val state: HandoffState, val detail: String)

internal enum class TimerMutationState { UPDATED, REJECTED, UNCERTAIN }
internal data class TimerMutationReceipt(val state: TimerMutationState, val detail: String, val timerId: String? = null)
