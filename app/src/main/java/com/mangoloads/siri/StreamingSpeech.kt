package com.mangoloads.siri

import java.io.File
import com.k2fsa.sherpa.onnx.*

/** Single-owner native resources. All calls on the capture worker. */
class StreamingSpeech(model: File) : StreamingAsr {
    private val recognizer = OnlineRecognizer(null, OnlineRecognizerConfig(
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(File(model, "encoder.onnx").path, File(model, "decoder.onnx").path, File(model, "joiner.onnx").path),
            tokens = File(model, "tokens.txt").path, numThreads = 2, provider = "cpu", modelType = "zipformer2"
        ),
        endpointConfig = EndpointConfig(
            rule1 = EndpointRule(false, 3.0f, 0.0f),
            rule2 = EndpointRule(true, 0.60f, 0.0f),
            // Manual capture has a shorter hard deadline; never force a result at that deadline.
            rule3 = EndpointRule(false, 0.0f, 60.0f)
        ),
        enableEndpoint = true, decodingMethod = "greedy_search"
    ))
    private var stream = try { recognizer.createStream() } catch (t: Throwable) {
        recognizer.release(); throw t
    }
    private var closed = false
    private var decodedSteps = 0L
    private var nonEmptyResults = 0L
    private var resultChanges = 0L
    private var lastObserved = ""
    fun traceValues() = longArrayOf(decodedSteps, nonEmptyResults, resultChanges)
    fun clearTraceCounters() { decodedSteps = 0; nonEmptyResults = 0; resultChanges = 0; lastObserved = "" }
    override fun accept(samples: FloatArray) {
        check(!closed)
        stream.acceptWaveform(samples, 16000)
        while (recognizer.isReady(stream)) { recognizer.decode(stream); decodedSteps++ }
    }
    override fun text(): String {
        check(!closed)
        val value = recognizer.getResult(stream).text.trim()
        if (value.isNotEmpty()) nonEmptyResults++
        if (value != lastObserved) resultChanges++
        lastObserved = value
        return value
    }
    /** Flush only a finished training utterance, never live command authority. */
    fun finishTrainingInput() {
        check(!closed)
        stream.inputFinished()
        while (recognizer.isReady(stream)) { recognizer.decode(stream); decodedSteps++ }
    }
    override fun endpoint(): Boolean { check(!closed); return recognizer.isEndpoint(stream) }
    /** Fresh utterance stream, same loaded recognizer; no second model initialization. */
    fun nextUtterance() {
        check(!closed)
        val next = recognizer.createStream()
        stream.release()
        stream = next
        lastObserved = ""
    }
    override fun close() {
        if (closed) return
        closed = true
        lastObserved = ""
        try { stream.release() } finally { recognizer.release() }
    }
}
