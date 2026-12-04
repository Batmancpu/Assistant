package com.mangoloads.siri

import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

internal class StreamingKeyword(model: File, threshold: Float = WakeThresholds.BASELINE) : KeywordDetector {
    private val spotter = KeywordSpotter(null, KeywordSpotterConfig(
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                File(model, "encoder.onnx").path,
                File(model, "decoder.onnx").path,
                File(model, "joiner.onnx").path
            ),
            tokens = File(model, "tokens.txt").path,
            numThreads = 1,
            provider = "cpu",
            modelType = "zipformer2"
        ),
        keywordsFile = File(model, "keywords.txt").path,
        keywordsThreshold = threshold
    ))
    private var stream = try { spotter.createStream() } catch (failure: Throwable) {
        spotter.release()
        throw failure
    }

    private var hitPending = false
    private var closed = false
    private var decodedSteps = 0L
    private var nonEmptyLabels = 0L
    private var hits = 0L
    fun traceValues() = longArrayOf(decodedSteps, nonEmptyLabels, hits)
    fun clearTraceCounters() { decodedSteps = 0; nonEmptyLabels = 0; hits = 0 }

    override fun accept(samples: FloatArray, firstSample: Long): WakeDetection? {
        check(!closed)
        require(firstSample >= 0 && samples.isNotEmpty() && firstSample <= Long.MAX_VALUE - samples.size)
        if (hitPending) return null
        stream.acceptWaveform(samples, 16000)
        // Upstream v2.0.3 consumes/deduplicates results on subsequent decode calls.
        // Read exactly once immediately after each decode; do not drain first.
        val matched = KeywordDecodeLoop.firstHit(
            { spotter.isReady(stream) }, { spotter.decode(stream); decodedSteps++ },
            { spotter.getResult(stream).keyword.also { if (it.isNotEmpty()) nonEmptyLabels++ } }, WakeConfig.RESULT_LABEL)
        if (!matched) return null
        hits++
        hitPending = true
        val end = firstSample + samples.size
        // Native silence resets change timestamp origin. Kotlin v2.0.3 omits
        // start_time, so no native token timestamp can establish capture position.
        // A bounded contiguous full-audio window is independent of that origin.
        return WakeDetection(WakeCaptureWindow.start(end),
            android.os.SystemClock.elapsedRealtimeNanos(), captureEndSample = end)
    }

    /** Training-only end-of-input flush. No capture-coordinate or execution evidence. */
    fun finishTrainingInput(): Boolean {
        check(!closed)
        if (hitPending) return true
        stream.inputFinished()
        val matched = KeywordDecodeLoop.firstHit(
            { spotter.isReady(stream) }, { spotter.decode(stream); decodedSteps++ },
            { spotter.getResult(stream).keyword.also { if (it.isNotEmpty()) nonEmptyLabels++ } }, WakeConfig.RESULT_LABEL)
        if (matched) { hits++; hitPending = true }
        return matched
    }

    override fun reset() {
        check(!closed)
        spotter.reset(stream)
        hitPending = false
    }

    /** Use a fresh stream so sample coordinates cannot leak between utterances. */
    fun nextUtterance() {
        check(!closed)
        val next = spotter.createStream()
        stream.release()
        stream = next
        hitPending = false
    }
    override fun close() {
        if (closed) return
        closed = true
        try { stream.release() } finally { spotter.release() }
    }
}
