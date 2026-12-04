package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

/** Deterministic integration of production gates; fake recognition outputs,
 * not an acoustic accuracy test or Android hardware execution. */
class IntegratedWakeCommandTest {
    private fun restricted(raw: String, hit: Boolean, final: String = raw): WakeTrialCommand? {
        if (!hit) return null
        val ring = PcmRing(WakeCaptureWindow.SAMPLES)
        val read = PcmReadPolicy()
        repeat(180) {
            assertEquals(PcmReadPolicy.Result.MORE, read.accept(160))
            assertEquals(PcmReadPolicy.Result.WAIT, read.accept(0))
            assertEquals(PcmReadPolicy.Result.FRAME, read.accept(160))
            ring.append(FloatArray(320))
        }
        val end = ring.endSample
        val wake = WakeDetection(WakeCaptureWindow.start(end), 1L, captureEndSample = end)
        val start = WakeCaptureWindow.retainedStart(wake, ring) ?: return null
        assertEquals(WakeCaptureWindow.SAMPLES, ring.copyFrom(start, FloatArray(WakeCaptureWindow.SAMPLES)))
        val command = WakeTrialCommand.fullCommand(raw) ?: return null
        val gate = SemanticEndpointer()
        repeat(35) { gate.frame(0f) }
        repeat(3) { gate.prepare(command, 100) }
        val result = gate.stableFinal(WakeTrialCommand.fullCommand(final) ?: return null, true) ?: return null
        return WakeTrialCommand.from(result)
    }

    @Test fun fullWakeTimerReachesRestrictedTypedActionAndTimerLedger() {
        val action = restricted("Hey Friday, set a timer for five minutes", true)!!
        assertEquals(WakeTrialCommand("timer", 300), action)
        val now = TimerClock(1000, 2000, 1)
        val id = "test-timer"
        val timers = TimerLedger.create(emptyList(), id, action.value * 1000L, now)!!
        assertEquals(300_000L, timers.single().remaining(now))
        assertNull(TimerLedger.create(timers, id, action.value * 1000L, now))
        assertTrue(WakeTrialCommand.fresh(1000, 1100, 0))
        assertFalse(WakeTrialCommand.fresh(1000, 1100, 1000))
    }

    @Test fun brightnessAndUnsafeOrAmbiguousPhrasesRemainSeparated() {
        assertEquals(WakeTrialCommand("brightness_up", 0), restricted("Hey Friday increase the brightness", true))
        assertEquals(WakeTrialCommand("brightness_down", 0), restricted("Hey Friday decrease the brightness", true))
        assertNull(restricted("Hey Friday increase the brightness", false))
        assertNull(restricted("Friday increase the brightness", true))
        assertNull(restricted("Hey Friday do not increase the brightness", true))
        assertNull(restricted("Hey Friday set a timer for five", true))
        assertNull(restricted("Hey Friday prepare a call", true))
        assertNull(restricted("Hey Friday increase the brightness", true, "Hey Friday decrease the brightness"))
        assertNull(restricted("Hey Friday set brightness to zero percent", true))
    }

    @Test fun foregroundCompleteFinalCanBeConsumedExactlyOnceAndOffInvalidatesIt() {
        val audio = AudioGate()
        val raw = "increase the brightness"
        val end = SemanticEndpointer()
        repeat(35) { end.frame(0f) }
        repeat(3) { end.prepare(raw, 100) }
        audio.enable(true)
        val token = audio.activate()!!
        assertTrue(audio.capturing(token))
        assertTrue(audio.finalizing(token))
        val preview = audio.finish(token, raw, end.stableFinal(raw, true))!!
        assertTrue(audio.consumeDirect(preview))
        assertFalse(audio.consumeDirect(preview))
        audio.enable(true)
        val next = audio.activate()!!
        assertTrue(audio.capturing(next))
        assertTrue(audio.finalizing(next))
        val cancelled = audio.finish(next, raw, end.stableFinal(raw, true))!!
        audio.disable()
        assertFalse(audio.consumeDirect(cancelled))
    }
}
