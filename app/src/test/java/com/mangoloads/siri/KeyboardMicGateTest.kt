package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    @Test fun simultaneousMicrophoneStartsHaveOneSessionOwner() {
        val gate = KeyboardMicGate()
        val participants = 24
        val ready = CountDownLatch(participants)
        val release = CountDownLatch(1)
        val accepted = Collections.synchronizedList(mutableListOf<Pair<Int, String>>())
        val workers = (1..participants).map { uid ->
            Thread {
                val token = java.util.UUID.randomUUID().toString()
                ready.countDown()
                if (release.await(2, TimeUnit.SECONDS) && gate.begin(uid, token, 10_000L) != null) {
                    accepted.add(uid to token)
                }
            }.also { it.start() }
        }
        assertTrue(ready.await(2, TimeUnit.SECONDS))
        release.countDown()
        workers.forEach { it.join(2_000L) }
        assertTrue(workers.none { it.isAlive })
        assertEquals(1, accepted.size)
        val (owner, token) = accepted.single()
        assertTrue(gate.owns(owner, token, 10_001L))
        assertNull(gate.begin(owner + 100, java.util.UUID.randomUUID().toString(), 10_002L))
    }

    @Test fun expiredOwnerCannotRenewAfterANewerSessionStarts() {
        val gate = KeyboardMicGate()
        assertNotNull(gate.begin(10, "old-session", 1_000L))
        assertNotNull(gate.begin(20, "new-session", 1_000L + KeyboardMicGate.LEASE_MS))
        assertFalse(gate.renew(10, "old-session", 1_000L + KeyboardMicGate.LEASE_MS + 1))
        assertTrue(gate.owns(20, "new-session", 1_000L + KeyboardMicGate.LEASE_MS + 2))
        assertFalse(gate.end(10, "old-session"))
    }
}
