package com.mangoloads.siri
import org.junit.Assert.*
import org.junit.Test

class AudioCoreTest {
    @Test fun anEqualGenerationFromAnotherGateCannotAuthorizeCapture() {
        val first = AudioGate().apply { enable(true) }
        val second = AudioGate().apply { enable(true) }
        val own = first.activate()!!
        val foreign = second.activate()!!
        assertEquals(own.generation, foreign.generation)
        assertFalse(first.capturing(foreign))
        assertTrue(first.capturing(own))
    }

    @Test fun disabledAndPermissionFailClosed() {
        val g = AudioGate()
        assertNull(g.activate())
        g.enable(false); assertNull(g.activate())
        g.enable(true); assertNotNull(g.activate())
        g.disable(); assertNull(g.activate())
    }
    @Test fun partialDuplicateAndLateResultsRejected() {
        val g = AudioGate(); g.enable(true)
        val t = g.activate()!!
        assertNull(g.activate()); assertNull(g.finish(t, "open files"))
        assertTrue(g.capturing(t)); assertNull(g.finish(t, "open files"))
        assertTrue(g.finalizing(t))
        val p = g.finish(t, "open files")!!
        assertEquals(PreviewCommand.OPEN_FILES, p.command)
        assertEquals(RecognitionEvidence.UNVERIFIED_ENDPOINT, p.evidence)
        assertNull(g.finish(t, "open files"))
        val t2 = g.activate()!!; assertNotEquals(t, t2)
        assertNull(g.finish(t, "open files")); assertFalse(g.capturing(t))
    }
    @Test fun cancelAndOffInvalidateFinalization() {
        val g = AudioGate(); g.enable(true)
        val t = g.activate()!!; g.capturing(t); g.finalizing(t)
        assertTrue(g.cancel(t)); assertNull(g.finish(t, "open files"))
        val t2 = g.activate()!!; g.capturing(t2); g.finalizing(t2)
        g.disable(); assertNull(g.finish(t2, "open files")); assertNull(g.activate())
    }

    @Test fun hardOffOrLockAfterFinalReceiptPreventsLateActionConsumption() {
        for (interrupt in listOf<(AudioGate) -> Unit>(
            { it.disable(StopReason.USER_DISABLED) },
            { it.suspend(StopReason.LIFECYCLE) }
        )) {
            val gate = AudioGate(); gate.enable(true)
            val token = gate.activate()!!
            assertTrue(gate.capturing(token)); assertTrue(gate.finalizing(token))
            val command = NativeCommandParser.parse("set a timer for five minutes")!!
            val receipt = gate.finish(token, "set a timer for five minutes", command)!!
            interrupt(gate)
            assertNull(gate.finish(token, "set a timer for five minutes", command))
            assertFalse(gate.consumeDirect(receipt))
        }
    }
    @Test fun wakeAndSuspensionRequireExplicitResume() {
        val g = AudioGate(); g.enable(true); assertTrue(g.listen())
        val t = g.activate()!!; assertTrue(g.capturing(t))
        g.suspend(StopReason.MIC_BUSY)
        assertFalse(g.finalizing(t)); assertNull(g.activate())
        g.enable(true); assertNotNull(g.activate())
    }
    @Test fun errorsAndUnsupportedTextFailClosed() {
        val g = AudioGate(); g.enable(true)
        val t = g.activate()!!; g.fail(t, StopReason.ENGINE_FAILURE)
        assertEquals(AudioState.ERROR,g.snapshot().state); assertNull(g.activate())
        g.enable(true); val t2 = g.activate()!!; g.capturing(t2); g.finalizing(t2)
        assertNull(g.finish(t2,"open whatsapp and send a message"))
        assertEquals(0L,g.snapshot().accepted)
    }
    @Test fun boundedRingRefusesMissingOrTruncatedSamples() {
        val ring = PcmRing(4)
        ring.append(floatArrayOf(1f,2f,3f))
        ring.append(floatArrayOf(4f,5f,6f))
        assertEquals(2L,ring.firstSample); assertEquals(6L,ring.endSample)
        assertNull(ring.copyFrom(1,FloatArray(4)))
        assertNull(ring.copyFrom(2,FloatArray(3)))
        val output = FloatArray(4)
        assertEquals(4,ring.copyFrom(2,output))
        assertArrayEquals(floatArrayOf(3f,4f,5f,6f),output,0f)
        ring.clear(); assertNull(ring.copyFrom(5,output))
        assertEquals(0,ring.copyFrom(6,output))
    }
}
