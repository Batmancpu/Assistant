package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class KeyboardMicGateTest {
    @Test fun acknowledgementRequiresReleaseOfPreviousWakeReservation() {
        val gate = KeyboardMicGate()
        assertTrue(gate.reserveWake(100))
        val grant = gate.begin(101, "a", 101)!!
        assertEquals(1L, grant.wakeRelease!!.count)
        assertFalse(gate.reserveWake(102))
        gate.releaseWake()
        assertEquals(0L, grant.wakeRelease.count)
        assertTrue(gate.owns(101, "a", 102))
        assertFalse(gate.reserveWake(103))
        assertTrue(gate.end(101, "a"))
        assertTrue(gate.reserveWake(104))
    }

    @Test fun leaseIsOwnedAndExpiresWhenKeyboardDies() {
        val gate = KeyboardMicGate()
        assertNotNull(gate.begin(101, "a", 100))
        assertNull(gate.begin(102, "b", 200))
        assertFalse(gate.renew(102, "a", 200))
        assertFalse(gate.end(101, "b"))
        assertTrue(gate.renew(101, "a", 4_000))
        assertFalse(gate.reserveWake(11_999))
        assertTrue(gate.reserveWake(12_000))
        assertFalse(gate.renew(101, "a", 12_001))
    }

    @Test fun invalidOrStaleWireRequestsDoNotQualify() {
        assertTrue(KeyboardMicGate.tokenValid("abcd1234-1234-1234-1234-abcdef123456"))
        assertFalse(KeyboardMicGate.tokenValid("bad"))
        assertFalse(KeyboardMicGate.fresh(-1, 100))
        assertFalse(KeyboardMicGate.fresh(100, 99))
        assertTrue(KeyboardMicGate.fresh(100, 2600))
        assertFalse(KeyboardMicGate.fresh(100, 2601))
    }
}
