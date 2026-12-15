package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class CheckLogTest {
    @Test fun journalContainsOnlySchemaFieldsAndEnumeratedCodes() {
        val entry = CheckLogPolicy.reduce(
            "firstTextMs=120 firstIntentMs=410 endpointMs=900 exact=false words=4 edits=1 wakePrefix=true parsed=true intentMatch=true stable=true asr=3,4,5",
            4, 1000
        )
        val encoded = CheckLogFormat.encode(entry)
        assertTrue(encoded.startsWith("2|1000|4|${CheckEvent.SPEECH.code}|"))
        assertEquals(encoded, CheckLogFormat.sanitize(encoded))
    }

    @Test fun actionAndUnknownMessagesNeverPersistTheirText() {
        val secret = "SENTINEL_USER_PHRASE_7f91"
        val action = CheckLogPolicy.reduce("action=call $secret result=$secret ms=33", 6, 45)
        val unknown = CheckLogPolicy.reduce("raw=$secret", 6, 46)
        val encoded = CheckLogFormat.encode(action) + CheckLogFormat.encode(unknown)
        assertFalse(encoded.contains(secret))
        assertTrue(encoded.contains("|${CheckEvent.ACTION.code}|"))
        assertTrue(encoded.contains("|${CheckEvent.OTHER.code}|"))
    }

    @Test fun malformedAndOversizedJournalsAreRejectedAndRetentionIsBounded() {
        val good = CheckLogFormat.encode(CheckLogEntry(1, 1, CheckEvent.OPEN))
        assertEquals(good, CheckLogFormat.sanitize(good + "transcript=private\n"))
        assertEquals("", CheckLogFormat.sanitize("x".repeat(CheckLogFormat.MAX_BYTES + 1)))
        var history = ""
        repeat(5000) { n ->
            history = CheckLogFormat.append(history, CheckLogEntry(n.toLong(), 4, CheckEvent.SAMPLE, n.toLong()))
            assertTrue(history.toByteArray(Charsets.US_ASCII).size <= CheckLogFormat.MAX_BYTES)
        }
        assertTrue(CheckLogFormat.sanitize(history).isNotEmpty())
        assertTrue(history.lines().last { it.isNotEmpty() }.startsWith("2|4999|4|"))
    }

    @Test fun reportFooterBindsExactUtf8BytesAndDetectsEdits() {
        val body="FRIDAY_CHECK_V2 schema=2\n2|100|4|7|1|0|0|0\n"
        val report=CheckReportFormat.create(body)
        assertTrue(CheckReportFormat.verifies(report))
        assertTrue(report.contains("reportBytes=${body.toByteArray(Charsets.UTF_8).size}"))
        assertFalse(CheckReportFormat.verifies(report.replace("100", "101")))
        assertFalse(CheckReportFormat.verifies(report+"extra"))
    }
}
