package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class DeviceActionReceiptTest {
    @Test fun onlyReadBackOrStateVerifiedResultsAreCompleted() {
        assertTrue(DeviceActionReceipt(DeviceActionState.VERIFIED, "Setting updated", 100).completed)
        assertFalse(DeviceActionReceipt(DeviceActionState.REQUESTED, "Media request handed off").completed)
        for (state in listOf(DeviceActionState.REJECTED, DeviceActionState.UNAVAILABLE, DeviceActionState.UNCERTAIN)) {
            assertFalse(DeviceActionReceipt(state, "Unavailable").completed)
            assertFalse(DeviceActionReceipt(state, "Unavailable").handedOff)
        }
    }

    @Test fun externalHandoffIsNeverReportedAsCompletedExecution() {
        assertEquals(HandoffState.STARTED, CommandHandoffReceipt(HandoffState.STARTED, "Handoff requested").state)
        assertNotEquals(DeviceActionState.VERIFIED.name, CommandHandoffReceipt(HandoffState.STARTED, "Handoff requested").state.name)
        assertEquals(HandoffState.DENIED, CommandHandoffReceipt(HandoffState.DENIED, "Android denied this handoff").state)
        assertEquals(HandoffState.UNAVAILABLE, CommandHandoffReceipt(HandoffState.UNAVAILABLE, "No handler").state)
    }

    @Test fun uncertainTimerMutationExplicitlyWarnsBeforeRetry() {
        val timer = TimerMutationReceipt(TimerMutationState.UNCERTAIN,
            "Timer was stored, but alert scheduling is uncertain; check timers before retrying", "timer-id")
        assertNotEquals(TimerMutationState.UPDATED, timer.state)
        assertTrue(timer.detail.contains("check timers before retrying"))
        assertEquals("timer-id", timer.timerId)
    }
}
