package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class FridayTraceTest {
    @Test fun everyEventHasAValidatedFixedSchema() {
        for (event in TraceEvent.entries) {
            val count = if (event.fields.isEmpty()) 0 else event.fields.split(',').size
            val line = TraceFormat.line(100, TraceSource.MANUAL, event, *LongArray(count) { it.toLong() })
            assertEquals(line.trimEnd(), TraceFormat.sanitized(line))
        }
    }

    @Test fun rejectsUnknownFieldsAndFreeTextAtExport() {
        val safe = TraceFormat.line(123, TraceSource.WAKE, TraceEvent.LEASE, 1L)
        val unsafe = safe + "123 WAKE LEASE acquired=private-text\n" +
            "123 WAKE LEASE acquired=1 transcript=hello\n" +
            "123 WAKE UNKNOWN arbitrary=42\n" +
            "123 OTHER OPEN\n"
        assertEquals(safe.trimEnd(), TraceFormat.sanitized(unsafe))
    }

    @Test fun rotationKeepsNewestCompleteEventsWithinBound() {
        var history = ""
        repeat(3000) { n ->
            history = TraceFormat.retain(history, TraceFormat.line(n.toLong(), TraceSource.MANUAL,
                TraceEvent.AUDIO_SUMMARY, 320L, 1L, 15L, 0L, 2L))
            assertTrue(history.length <= TraceFormat.MAX_BYTES)
        }
        assertEquals(history.trimEnd(), TraceFormat.sanitized(history))
        assertTrue(history.trimEnd().lines().last().startsWith("2999 MANUAL"))
        assertFalse(history.startsWith("0 MANUAL"))
    }

    @Test fun endpointReportsSilenceAndStabilityWithoutText() {
        val gate = SemanticEndpointer()
        gate.prepare("set a timer for five minutes", 100)
        val missingEndpoint = gate.traceValues(false)
        assertEquals(1L, missingEndpoint[3])
        assertEquals(1L, missingEndpoint[4])
        assertEquals(0L, missingEndpoint[5])
        repeat(35) { gate.frame(0f) }
        repeat(2) { gate.prepare("set a timer for five minutes", 100) }
        assertEquals(4L, gate.traceValues(true)[5])
    }
}
