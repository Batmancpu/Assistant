package com.mangoloads.siri

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeReadinessTest {
    private fun snapshot(state: WakeTrialState, age: Long = 0L, bootMatches: Boolean = true) =
        WakeRuntimeSnapshot(state, age, bootMatches)

    @Test fun requestAndServiceCreationNeverMeanListening() {
        assertEquals(WakeReadinessStatus.UNAVAILABLE, WakeReadiness.status(null, false))
        assertEquals(WakeReadinessStatus.PREPARING,
            WakeReadiness.status(snapshot(WakeTrialState.PREPARING), true))
        assertEquals(WakeReadinessStatus.PREPARING,
            WakeReadiness.status(snapshot(WakeTrialState.RECOVERING), true))
    }

    @Test fun onlyFreshLiveUnsilencedListeningEvidenceIsReady() {
        assertEquals(WakeReadinessStatus.READY,
            WakeReadiness.status(snapshot(WakeTrialState.LISTENING, 65_000L), true))
        assertEquals(WakeReadinessStatus.STALE,
            WakeReadiness.status(snapshot(WakeTrialState.LISTENING, 65_001L), true))
        assertEquals(WakeReadinessStatus.STALE,
            WakeReadiness.status(snapshot(WakeTrialState.LISTENING, bootMatches = false), true))
        assertEquals(WakeReadinessStatus.UNAVAILABLE,
            WakeReadiness.status(snapshot(WakeTrialState.LISTENING), false))
    }

    @Test fun waitingAndTerminalStatesHaveDistinctOutcomes() {
        assertEquals(WakeReadinessStatus.WAITING_FOR_MICROPHONE,
            WakeReadiness.status(snapshot(WakeTrialState.BUSY), true))
        assertEquals(WakeReadinessStatus.PROCESSING,
            WakeReadiness.status(snapshot(WakeTrialState.DETECTED), true))
        assertEquals(WakeReadinessStatus.PAUSED,
            WakeReadiness.status(snapshot(WakeTrialState.LIMITED), true))
        assertEquals(WakeReadinessStatus.UNAVAILABLE,
            WakeReadiness.status(snapshot(WakeTrialState.STOPPED), true))
    }
}
