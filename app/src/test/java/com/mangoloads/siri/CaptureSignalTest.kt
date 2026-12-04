package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class CaptureSignalTest {
    @Test fun silenceIsDistinguishedFromConstantOffsetAndAlternatingSignal() {
        val silence = CaptureSignal()
        silence.observe(ShortArray(320))
        assertArrayEquals(longArrayOf(320, 0, 0, 1000, 0, 0), silence.values())
        val dc = CaptureSignal()
        dc.observe(ShortArray(320) { 8192 })
        assertArrayEquals(longArrayOf(320, 250, 250, 0, 0, 0), dc.values())
        val wave = CaptureSignal()
        wave.observe(ShortArray(320) { if (it % 2 == 0) 8192 else -8192 })
        assertArrayEquals(longArrayOf(320, 250, 0, 0, 0, 996), wave.values())
    }
}
