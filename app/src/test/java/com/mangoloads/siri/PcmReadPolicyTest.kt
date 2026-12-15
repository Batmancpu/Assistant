package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class PcmReadPolicyTest {
    @Test fun partialReadsAndTransientZerosOnlyEmitCompleteFrames() {
        val reader = PcmReadPolicy(320, 3)
        assertEquals(PcmReadPolicy.Result.MORE, reader.accept(100))
        assertEquals(PcmReadPolicy.Result.WAIT, reader.accept(0))
        assertEquals(100, reader.filled)
        assertEquals(PcmReadPolicy.Result.FRAME, reader.accept(220))
        assertEquals(0, reader.filled)
        assertEquals(1L, reader.partialReads)
        assertEquals(1L, reader.emptyReads)
    }

    @Test fun emptyReadsAreBoundedAndProgressResetsTheBudget() {
        val reader = PcmReadPolicy(320, 2)
        assertEquals(PcmReadPolicy.Result.WAIT, reader.accept(0))
        assertEquals(PcmReadPolicy.Result.MORE, reader.accept(1))
        assertEquals(PcmReadPolicy.Result.WAIT, reader.accept(0))
        assertEquals(PcmReadPolicy.Result.STALLED, reader.accept(0))
    }

    @Test fun deadRecorderAndErrorsNeverEmitIncompleteFrame() {
        val reader = PcmReadPolicy()
        assertEquals(PcmReadPolicy.Result.MORE, reader.accept(160))
        assertEquals(PcmReadPolicy.Result.DEAD, reader.accept(-6))
        assertEquals(PcmReadPolicy.Result.ERROR, reader.accept(161))
        assertEquals(PcmReadPolicy.Result.ERROR, reader.accept(-3))
        assertEquals(160, reader.filled)
        // Recovery creates a new policy, not a continuation of this partial frame.
        assertEquals(0, PcmReadPolicy().filled)
    }

    @Test fun boundedCaptureQueueCopiesOrdersAndClearsFrames() {
        val queue = CaptureFrameQueue(2)
        val first = ShortArray(320) { it.toShort() }
        assertTrue(queue.offer(0L, 100L, first))
        first.fill(0)
        assertTrue(queue.offer(320L, 200L, ShortArray(320) { 7 }))
        assertFalse(queue.offer(640L, 300L, ShortArray(320) { 9 }))
        assertEquals(2, queue.size())
        val a = queue.poll(1)!!
        val b = queue.poll(1)!!
        assertEquals(0L, a.firstSample); assertEquals(320L, b.firstSample)
        assertEquals(100L, a.capturedAtNanos); assertEquals(200L, b.capturedAtNanos)
        assertEquals(319.toShort(), a.samples.last())
        assertEquals(7.toShort(), b.samples.first())
        a.samples.fill(0); b.samples.fill(0)
        assertTrue(queue.offer(640L, 300L, ShortArray(320) { 11 }))
        queue.clear()
        assertTrue(queue.isEmpty())
    }

    @Test fun captureAndReplayShareExactPcm16Normalization() {
        val pcm = shortArrayOf(Short.MIN_VALUE, -16_384, -1, 0, 1, 16_384, Short.MAX_VALUE)
        val expected = floatArrayOf(-1f, -0.5f, -1f / 32768f, 0f, 1f / 32768f, 0.5f, 32767f / 32768f)
        val capture = FloatArray(pcm.size)
        val replay = FloatArray(pcm.size)
        val offsetFixture = ShortArray(pcm.size + 4) { 123 }
        pcm.copyInto(offsetFixture, 2)
        val offsetReplay = FloatArray(pcm.size)
        Pcm16FrameConverter.convert(pcm, capture)
        Pcm16FrameConverter.convert(pcm, replay)
        Pcm16FrameConverter.convert(offsetFixture, 2, offsetReplay)
        assertArrayEquals(expected, capture, 0f)
        assertArrayEquals(capture, replay, 0f)
        assertArrayEquals(capture, offsetReplay, 0f)
    }

    @Test fun calibrationComparesWithInstalledThresholdAndCanReturnToBaseline() {
        val trial = WakeCalibration(0.20f)
        repeat(20) { trial.record(listOf(true, true, false), true) }
        repeat(5) { trial.record(listOf(true, true, false), true) }
        trial.record(listOf(true, false, false), true)
        repeat(4) { trial.record(listOf(false, false, false), true) }
        assertEquals(WakeThresholds.BASELINE, trial.eligibleThreshold()!!, 0.001f)
    }

    @Test fun calibrationCannotReplaceAnAlreadyBetterInstalledThreshold() {
        val trial = WakeCalibration(0.20f)
        repeat(20) { trial.record(listOf(true, true, false), true) }
        repeat(5) { trial.record(listOf(true, true, false), true) }
        repeat(5) { trial.record(listOf(false, false, false), true) }
        assertNull(trial.eligibleThreshold())
    }
}
