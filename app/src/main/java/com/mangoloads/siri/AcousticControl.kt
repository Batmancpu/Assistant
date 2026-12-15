package com.mangoloads.siri

import android.content.Context
import android.os.SystemClock

/** CI-verified synthetic speech, never user audio. Always discard test streams
 * before opening the microphone. This path has no command execution authority. */
internal object AcousticControl {
    private var asrPassedInProcess = false
    fun checkManual(context: Context, source: TraceSource, speech: StreamingSpeech): Boolean {
        if (asrPassedInProcess) return true
        return check(context, source, speech, emptyList()).also { asrPassedInProcess = it }
    }
    private fun samples(context: Context): ShortArray {
        val data = context.assets.open("acoustic-control.pcm").use { input ->
            val bytes = input.readNBytes(160001)
            require(bytes.isNotEmpty() && bytes.size <= 160000 && bytes.size % 640 == 0)
            bytes
        }
        return ShortArray(data.size / 2) { i ->
            ((data[2 * i].toInt() and 255) or (data[2 * i + 1].toInt() shl 8)).toShort()
        }.also { data.fill(0) }
    }

    fun check(context: Context, source: TraceSource, speech: StreamingSpeech?,
        detectors: List<StreamingKeyword>): Boolean {
        val start = SystemClock.elapsedRealtime()
        var asrPassed = false
        var hits = 0L
        var loaded = false
        var pcm: ShortArray? = null
        val frame = FloatArray(320)
        try {
            val input = samples(context)
            pcm = input
            loaded = true
            for (offset in input.indices step frame.size) {
                for (i in frame.indices) frame[i] = input[offset + i] / 32768f
                speech?.accept(frame)
                detectors.forEachIndexed { i, detector ->
                    if (hits and (1L shl i) == 0L && detector.accept(frame, offset.toLong()) != null)
                        hits = hits or (1L shl i)
                }
            }
            asrPassed = speech?.text()?.replace(Regex("[^A-Za-z ]"), "")?.trim()?.equals("hey friday", ignoreCase = true) == true
            return (speech == null || asrPassed) && (detectors.isEmpty() || hits != 0L)
        } finally {
            pcm?.fill(0)
            frame.fill(0f)
            FridayTrace.event(context, source, TraceEvent.ACOUSTIC_CONTROL, loaded.bit(),
                (speech != null).bit(), asrPassed.bit(), detectors.size.toLong(), hits)
            FridayTrace.event(context, source, TraceEvent.ACOUSTIC_CONTROL_TIME,
                (SystemClock.elapsedRealtime() - start).coerceAtLeast(0),
                ((speech == null || asrPassed) && (detectors.isEmpty() || hits != 0L)).bit())
            // No test transcript, acoustic state, or simulated keyword can
            // become input to the actual command session.
            speech?.let { it.nextUtterance(); it.clearTraceCounters() }
            detectors.forEach { it.nextUtterance(); it.clearTraceCounters() }
        }
    }
}

/** Aggregate signal shape, no PCM or speech content stored. */
internal class CaptureSignal {
    private var samples = 0L
    private var square = 0.0
    private var dc = 0.0
    private var zero = 0L
    private var clipped = 0L
    private var crossings = 0L
    private var previous = 0
    fun observe(pcm: ShortArray) {
        var sum = 0L
        for (raw in pcm) {
            val v = raw.toInt()
            sum += v
            square += v.toDouble() * v
            if (v == 0) zero++
            if (v >= 32760 || v <= -32760) clipped++
            if ((v > 0 && previous < 0) || (v < 0 && previous > 0)) crossings++
            if (v != 0) previous = v
        }
        dc += kotlin.math.abs(sum.toDouble())
        samples += pcm.size
    }
    fun values(): LongArray {
        val n = samples.coerceAtLeast(1)
        return longArrayOf(samples, (kotlin.math.sqrt(square / n) * 1000 / 32768).toLong(),
            (dc * 1000 / n / 32768).toLong(), zero * 1000 / n, clipped * 1000 / n, crossings * 1000 / n)
    }
}
