package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class PermissionRegistryTest {
    @Test fun liveGrantWinsOverHistoricalDenial() {
        assertEquals(AccessState.GRANTED, PermissionRegistry.runtimeState(true, true, false))
        assertEquals(AccessState.REQUESTABLE, PermissionRegistry.runtimeState(false, false, false))
        assertEquals(AccessState.REQUESTABLE, PermissionRegistry.runtimeState(false, true, true))
        assertEquals(AccessState.SETTINGS_REQUIRED, PermissionRegistry.runtimeState(false, true, false))
    }

    @Test fun selectedButInactiveAssistantDoesNotAdvanceSetup() {
        val snapshot = PermissionSnapshot(mapOf(
            FridayCapability.MICROPHONE to AccessState.GRANTED,
            FridayCapability.ASSISTANT to AccessState.INACTIVE,
            FridayCapability.NOTIFICATIONS to AccessState.SETTINGS_REQUIRED,
            FridayCapability.MEDIA to AccessState.GRANTED
        ), assistantRoleHeld = true)
        assertTrue(snapshot.assistantRoleHeld)
        assertFalse(snapshot.granted(FridayCapability.ASSISTANT))
        assertFalse(snapshot.granted(FridayCapability.NOTIFICATIONS))
        assertEquals(setOf(1, 7), snapshot.completedSetupSteps())
        assertEquals(2, SetupFlow.advance(1, snapshot.completedSetupSteps()))
    }

    @Test fun unknownCapabilitiesFailClosedAndStatusIsContentFree() {
        val snapshot = PermissionSnapshot(emptyMap(), false)
        assertTrue(snapshot.completedSetupSteps().isEmpty())
        assertFalse(snapshot.granted(FridayCapability.EXACT_ALARMS))
        assertFalse(snapshot.granted(FridayCapability.MEDIA))
        assertEquals(6, snapshot.summary().lines().size)
        assertTrue(snapshot.summary().lines().all { it.endsWith("Unavailable") })
    }
}
