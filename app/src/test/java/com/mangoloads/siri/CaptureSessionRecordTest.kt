package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class CaptureSessionRecordTest {
    @Test fun activeReceiptIsContentFreeAndRoundTripsExactly() {
        val receipt = CaptureReceipt(
            "01234567-89ab-cdef-0123-456789abcdef", 9L, 44, 123_456L, CapturePath.REVIEW_CANCEL
        )
        val bytes = CaptureSessionRecord.encode(receipt)
        assertEquals(receipt, CaptureSessionRecord.decode(bytes))
        assertTrue(bytes.size < 128)
        assertFalse(bytes.decodeToString().contains("cancel"))
    }

    @Test fun malformedOrUnknownReceiptsFailClosed() {
        listOf(
            ByteArray(0),
            "v1|44|0|1|MANUAL_COMMAND|01234567-89ab-cdef-0123-456789abcdef".encodeToByteArray(),
            "v1|44|1|1|UNRECOGNIZED|01234567-89ab-cdef-0123-456789abcdef".encodeToByteArray(),
            "v2|44|1|1|MANUAL_COMMAND|01234567-89ab-cdef-0123-456789abcdef".encodeToByteArray(),
            ByteArray(257)
        ).forEach { assertNull(CaptureSessionRecord.decode(it)) }
    }

    @Test fun generationAdvancesOnlyWithinTheSameBoot() {
        val previous = CaptureReceipt("01234567-89ab-cdef-0123-456789abcdef", 8L, 44, 99L, CapturePath.MANUAL_COMMAND)
        assertEquals(9L, CaptureSessionRecord.nextGeneration(previous, 44))
        assertEquals(1L, CaptureSessionRecord.nextGeneration(previous, 45))
        assertEquals(1L, CaptureSessionRecord.nextGeneration(null, 44))
    }
}
