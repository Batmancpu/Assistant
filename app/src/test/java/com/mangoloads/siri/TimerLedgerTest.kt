package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class TimerLedgerTest {
    private val now = TimerClock(1000, 1_000_000, 4)

    @Test fun correctionRetainsIdentityAndOtherTimers() {
        var ledger = TimerLedger.create(emptyList(), "one", 60_000, now)!!
        ledger = TimerLedger.create(ledger, "two", 120_000, now)!!
        val corrected = TimerLedger.change(ledger, "one", TimerChange.REPLACE, 30_000, now)!!
        assertEquals(listOf("one", "two"), corrected.map { it.id })
        assertEquals(30_000L, corrected[0].remaining(now))
        assertEquals(ledger[1], corrected[1])
        assertNull(TimerLedger.change(ledger, "unrelated", TimerChange.CANCEL, 0, now))
        assertNull(TimerLedger.create(ledger, "one", 60_000, now))
    }

    @Test fun monotonicCountdownPauseResumeAndBootRecovery() {
        val original = TimerLedger.create(emptyList(), "one", 60_000, now)!!
        val shifted = now.copy(elapsed = 11000, wall = 2_000_000)
        assertEquals(50_000L, original.first().remaining(shifted))
        val paused = TimerLedger.change(original, "one", TimerChange.PAUSE, 0, shifted)!!
        assertEquals(50_000L, paused.first().remaining(TimerClock(1, 9_000_000, 5)))
        val resumed = TimerLedger.change(paused, "one", TimerChange.RESUME, 0, shifted)!!
        assertEquals(40_000L, resumed.first().remaining(TimerClock(1, 2_010_000, 5)))
    }

    @Test fun contextExpiresAndCanBeCleared() {
        val context = TimerContext()
        context.select("one", 1)
        assertEquals("one", context.resolve(90_000))
        assertNull(context.resolve(90_001))
        context.clear()
        assertNull(context.resolve(1))
    }
}
