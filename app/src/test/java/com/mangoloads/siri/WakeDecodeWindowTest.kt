package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class WakeDecodeWindowTest {
    @Test fun readsTransientHitBeforeAnotherDecodeCanOverwriteIt() {
        val results = listOf("", WakeConfig.RESULT_LABEL, "")
        var decoded = 0
        var reads = 0
        val hit = KeywordDecodeLoop.firstHit(
            { decoded < results.size },
            { decoded++ },
            { reads++; results[decoded - 1] },
            WakeConfig.RESULT_LABEL
        )
        assertTrue(hit)
        assertEquals(2, decoded)
        assertEquals(decoded, reads)
        // Reading only after draining all three iterations would have missed it.
        assertEquals("", results.last())
    }

    @Test fun noReadyDecodeCannotReturnStaleNativeResult() {
        var reads = 0
        assertFalse(KeywordDecodeLoop.firstHit({ false }, { fail("No decode ready") },
            { reads++; WakeConfig.RESULT_LABEL }, WakeConfig.RESULT_LABEL))
        assertEquals(0, reads)
    }

    @Test fun longRecordingUsesCaptureCoordinatesRatherThanNativeSegmentOffset() {
        val ring = PcmRing(WakeCaptureWindow.SAMPLES)
        ring.append(FloatArray(100_000))
        val hit = WakeDetection(52_000, 1, phraseStartSample = 100, captureEndSample = 100_000)
        assertEquals(52_000L, WakeCaptureWindow.retainedStart(hit, ring))
        assertEquals(48_000, ring.copyFrom(52_000, FloatArray(48_000)))
        assertNull(WakeCaptureWindow.retainedStart(hit.copy(captureEndSample = 99_680), ring))
        assertNull(WakeCaptureWindow.retainedStart(hit.copy(retainedSample = 100), ring))
        assertNull(WakeCaptureWindow.retainedStart(hit.copy(captureEndSample = null), ring))
        ring.clear()
        assertNull(WakeCaptureWindow.retainedStart(hit, ring))
    }

    @Test fun initialWindowStartsAtFirstCapturedSample() {
        val ring = PcmRing(WakeCaptureWindow.SAMPLES)
        ring.append(FloatArray(3200))
        val hit = WakeDetection(0, 1, captureEndSample = 3200)
        assertEquals(0L, WakeCaptureWindow.retainedStart(hit, ring))
    }
}
