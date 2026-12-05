package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class SemanticEndpointerTest {
    @Test fun neverAcceptsStablePrefixWithoutNativeEndpointAndCompleteSemantics() {
        val gate = SemanticEndpointer()
        repeat(50) { gate.frame(0f) }
        repeat(2) { gate.prepare("set a timer for twenty", 100) }
        assertFalse(gate.mayFinish(true))
        gate.prepare("set a timer for twenty minutes", 100)
        assertFalse(gate.mayFinish(true))
        gate.prepare("set a timer for twenty minutes", 100)
        assertFalse(gate.mayFinish(false))
        assertTrue(gate.mayFinish(true))
        gate.frame(0.5f)
        assertFalse(gate.mayFinish(true))
    }

    @Test fun transientSamplePeakDoesNotMaskQuietAndSpeechStillResetsIt() {
        val gate = SemanticEndpointer()
        repeat(50) { gate.frame(FloatArray(320).also { it[42] = 0.04f }) }
        repeat(2) { gate.prepare("set a timer for five minutes", 100) }
        assertFalse(gate.mayFinish(false))
        assertTrue(gate.mayFinish(true))
        assertTrue(gate.stableQuietEndpoint(true, 600))
        gate.frame(FloatArray(320) { if (it % 2 == 0) 0.05f else -0.05f })
        assertFalse(gate.mayFinish(true))
        assertFalse(gate.stableQuietEndpoint(true, 600))
    }

    @Test fun correctionRejectsPartialNegativeAndCompoundInstructions() {
        assertEquals(NativeCommand.Timer(1800),
            NativeCommandParser.parse("set a timer for twenty minutes, actually thirty minutes"))
        assertNull(NativeCommandParser.parse("set a timer for twenty minutes actually thirty"))
        assertNull(NativeCommandParser.parse("do not set a timer for twenty minutes actually thirty minutes"))
        assertNull(NativeCommandParser.parse("set a timer for twenty minutes actually thirty minutes and open files"))
    }
}
