package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class DirectFinalEvidenceTest {
    private fun finalize(gate: AudioGate, text: String, stable: NativeCommand?): RecognitionPreview {
        gate.enable(true)
        val token = gate.activate()!!
        assertTrue(gate.capturing(token))
        assertTrue(gate.finalizing(token))
        return gate.finish(token, text, stable)!!
    }

    @Test fun directActionsRequireExactStableResultAndObjectIdentity() {
        val gate = AudioGate()
        val raw = "set a timer for five minutes"
        val result = finalize(gate, raw, NativeCommand.Timer(300))
        assertEquals(RecognitionEvidence.STABLE_ACOUSTIC_FINAL, result.evidence)
        assertFalse(gate.consumeDirect(result.copy()))
        assertTrue(gate.consumeDirect(result))
        assertFalse(gate.consumeDirect(result))
    }

    @Test fun mismatchedOrMissingStableFinalCannotExecute() {
        val gate = AudioGate()
        val raw = "set a timer for five minutes"
        val unverified = finalize(gate, raw, NativeCommand.Timer(600))
        assertEquals(RecognitionEvidence.UNVERIFIED_ENDPOINT, unverified.evidence)
        assertFalse(gate.consumeDirect(unverified))
        assertFalse(gate.consumeDirect(finalize(gate, raw, null)))
    }

    @Test fun offAndNewActivationInvalidatePriorResult() {
        val gate = AudioGate()
        val raw = "increase the brightness"
        val command = NativeCommand.Device(DeviceControl.BRIGHTNESS_UP)
        val old = finalize(gate, raw, command)
        gate.disable()
        assertFalse(gate.consumeDirect(old))
        val next = finalize(gate, raw, command)
        gate.enable(true)
        assertFalse(gate.consumeDirect(next))
    }

    @Test fun stableNonAllowlistedCommandDoesNotGainAuthority() {
        val gate = AudioGate()
        val result = finalize(gate, "prepare a call", NativeCommand.Communication(CommunicationChannel.DIAL))
        assertEquals(RecognitionEvidence.STABLE_ACOUSTIC_FINAL, result.evidence)
        assertFalse(gate.consumeDirect(result))
    }
}
