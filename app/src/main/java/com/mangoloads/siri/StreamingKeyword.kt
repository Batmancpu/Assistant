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

    override fun accept(samples: FloatArray, firstSample: Long): WakeDetection? {
        stream.acceptWaveform(samples, 16000)
        while (spotter.isReady(stream)) spotter.decode(stream)
        val result = spotter.getResult(stream)
        if (result.keyword != WakeConfig.RESULT_LABEL) return null
        val lastToken = result.timestamps.lastOrNull() ?: return null
        if (!lastToken.isFinite() || lastToken < 0) return null
        // Token timestamps identify onsets; retain the last token's tail for the foreground trial.
        val onsetSample = (lastToken * 16_000).toLong()
        if (onsetSample >= firstSample + samples.size) return null
        val phraseStart = result.timestamps.firstOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= lastToken }
            ?.let { (it * 16_000).toLong() }
        return WakeDetection(onsetSample, android.os.SystemClock.elapsedRealtimeNanos(), phraseStart)
    }

    override fun reset() = spotter.reset(stream)

    /** Use a fresh stream so sample coordinates cannot leak between utterances. */
    fun nextUtterance() {
        val next = spotter.createStream()
        stream.release()
        stream = next
    }
    override fun close() {
        try { stream.release() } finally { spotter.release() }
    }
}
