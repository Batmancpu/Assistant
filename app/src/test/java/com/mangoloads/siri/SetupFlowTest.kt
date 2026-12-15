package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class SetupFlowTest {
    @Test fun installedModelsDoNotRequireReinstallation() {
        assertEquals(1, SetupFlow.advance(0, setOf(0)))
        assertEquals(4, SetupFlow.advance(0, setOf(0, 1, 2, 3)))
    }

    @Test fun deniedPermissionDoesNotSilentlyAdvance() {
        assertEquals(1, SetupFlow.advance(1, setOf(0, 2, 3)))
        assertEquals(4, SetupFlow.advance(4, setOf(5, 6)))
    }

    @Test fun setupRemainsCompleteAndStepBoundsAreSafe() {
        assertEquals(9, SetupFlow.advance(9, emptySet()))
        assertEquals(0, SetupFlow.advance(-1, emptySet()))
        assertEquals(9, SetupFlow.advance(100, emptySet()))
    }

    @Test fun manualCommandNeedsOnlySpeechModelAndMicrophone() {
        assertTrue(SetupFlow.manualCommandReady(speechModelReady = true, microphoneGranted = true))
        assertFalse(SetupFlow.manualCommandReady(speechModelReady = false, microphoneGranted = true))
        assertFalse(SetupFlow.manualCommandReady(speechModelReady = true, microphoneGranted = false))
    }

    @Test fun staleOrUnknownPermissionContinuationCannotStartCapture() {
        assertTrue(SetupFlow.fresh(108, 100, 150))
        assertFalse(SetupFlow.fresh(108, 100, 90_101))
        assertFalse(SetupFlow.fresh(108, 100, 99))
        assertFalse(SetupFlow.fresh(999, 100, 150))
        assertFalse(SetupFlow.fresh(108, 0, 150))
    }
}
