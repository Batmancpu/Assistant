package com.mangoloads.siri

/** Process-local safety boundary; no Android dependencies or execution authority. */
enum class AudioState { DISABLED, WAITING, LISTENING, ACTIVATED, CAPTURING, FINALIZING, SUSPENDED, ERROR }
enum class StopReason { NONE, USER_DISABLED, CANCELLED, PERMISSION, MIC_BUSY, TIMEOUT, NO_MATCH, ENGINE_FAILURE, LIFECYCLE }
enum class PreviewCommand { OPEN_WHATSAPP, OPEN_FILES, OPEN_SETTINGS, MEDIA_PAUSE, MEDIA_PLAY, MEDIA_NEXT, MEDIA_PREVIOUS, TORCH_ON, TORCH_OFF, NATIVE_HANDOFF }
enum class RecognitionEvidence { UNVERIFIED_ENDPOINT, STABLE_ACOUSTIC_FINAL }
class SessionToken internal constructor(val generation: Long)
data class AudioSnapshot(val state: AudioState, val generation: Long, val reason: StopReason, val accepted: Long, val rejected: Long)
/** Deliberately NOT an execution token. An uncalibrated ASR endpoint cannot authorize an action. */
data class RecognitionPreview(val session: SessionToken, val command: PreviewCommand, val evidence: RecognitionEvidence, val instruction: NativeCommand? = null)
interface StreamingAsr : AutoCloseable {
    fun accept(samples: FloatArray)
    fun endpoint(): Boolean
    fun text(): String
}
/** Native timestamps are segment-local, not capture coordinates after automatic silence resets. */
data class WakeDetection(val retainedSample: Long, val detectedAtNanos: Long,
    val phraseStartSample: Long? = null, val captureEndSample: Long? = null)

/** Preserve the first positive result; subsequent native decodes can consume/replace it. */
internal object KeywordDecodeLoop {
    fun firstHit(ready: () -> Boolean, decode: () -> Unit, label: () -> String, expected: String): Boolean {
        while (ready()) {
            decode()
            if (label() == expected) return true
        }
        return false
    }
}

/** Bounded recording-coordinate window, NOT a claimed exact wake boundary. */
internal object WakeCaptureWindow {
    const val SAMPLES = 48_000

    fun start(end: Long): Long {
        require(end >= 0)
        return (end - SAMPLES).coerceAtLeast(0)
    }

    fun retainedStart(hit: WakeDetection, history: PcmRing): Long? {
        val end = hit.captureEndSample ?: return null
        if (end != history.endSample || hit.retainedSample != start(end)) return null
        // Missing prefix is rejected, not silently replaced by a clipped tail.
        return hit.retainedSample.takeIf { it >= history.firstSample && it < history.endSample }
    }
}
interface KeywordDetector : AutoCloseable {
    fun accept(samples: FloatArray, firstSample: Long): WakeDetection?
    fun reset()
}
object WakeConfig {
    const val PHRASE = "Hey Friday"
    internal const val RESULT_LABEL = "HEY_FRIDAY"
}

class AudioGate {
    private var generation = 0L
    private var activeToken: SessionToken? = null
    private var directPreview: RecognitionPreview? = null
    private var state = AudioState.DISABLED
    private var reason = StopReason.NONE
    private var accepted = 0L
    private var rejected = 0L

    @Synchronized fun snapshot() = AudioSnapshot(state, generation, reason, accepted, rejected)
    @Synchronized fun enable(permission: Boolean) {
        if (state != AudioState.DISABLED && state != AudioState.SUSPENDED && state != AudioState.ERROR && state != AudioState.WAITING) return
        generation++
        state = AudioState.WAITING
        reason = if (permission) StopReason.NONE else StopReason.PERMISSION
    }
    @Synchronized fun listen(): Boolean {
        if (state != AudioState.WAITING || reason != StopReason.NONE) return false
        state = AudioState.LISTENING
        return true
    }
    @Synchronized fun activate(): SessionToken? {
        if ((state != AudioState.WAITING && state != AudioState.LISTENING) || reason != StopReason.NONE) return null
        generation++
        directPreview = null
        state = AudioState.ACTIVATED
        return SessionToken(generation).also { activeToken = it }
    }
    @Synchronized fun current(token: SessionToken) = token === activeToken && token.generation == generation && state != AudioState.DISABLED && state != AudioState.SUSPENDED && state != AudioState.ERROR
    @Synchronized fun capturing(token: SessionToken): Boolean {
        if (!current(token) || state != AudioState.ACTIVATED) return false
        state = AudioState.CAPTURING
        return true
    }
    @Synchronized fun finalizing(token: SessionToken): Boolean {
        if (!current(token) || state != AudioState.CAPTURING) return false
        state = AudioState.FINALIZING
        return true
    }
    @Synchronized fun finish(token: SessionToken, raw: String, stableFinal: NativeCommand? = null): RecognitionPreview? {
        if (!current(token) || state != AudioState.FINALIZING) return null
        val normalized = NativeCommandParser.normalize(raw)
        val instruction = NativeCommandParser.parseNormalized(normalized)
        val command = CommandPreview.classifyNormalized(normalized)?.let { PreviewCommand.valueOf(it) }
            ?: instruction?.let { PreviewCommand.NATIVE_HANDOFF }
        state = AudioState.WAITING
        reason = StopReason.NONE
        if (command == null) { rejected++; return null }
        accepted++
        val verified = instruction != null && instruction == stableFinal
        return RecognitionPreview(token, command,
            if (verified) RecognitionEvidence.STABLE_ACOUSTIC_FINAL else RecognitionEvidence.UNVERIFIED_ENDPOINT,
            instruction).also {
            directPreview = if (verified && instruction?.let { value -> WakeTrialCommand.from(value) } != null) it else null
        }
    }
    /** Only the actual, one-shot restricted final result from this gate may dispatch. */
    @Synchronized fun consumeDirect(preview: RecognitionPreview): Boolean {
        if (state != AudioState.WAITING || !current(preview.session) || directPreview !== preview) return false
        directPreview = null
        return true
    }
    @Synchronized fun cancel(token: SessionToken, why: StopReason = StopReason.CANCELLED): Boolean {
        if (!current(token) || state !in setOf(AudioState.ACTIVATED, AudioState.CAPTURING, AudioState.FINALIZING)) return false
        generation++
        rejected++
        state = AudioState.WAITING
        // Cancellation is recoverable; reason is reported by caller, not a blocked activation.
        reason = StopReason.NONE
        return true
    }
    @Synchronized fun fail(token: SessionToken, why: StopReason) {
        if (!current(token)) return
        generation++
        rejected++
        state = AudioState.ERROR
        reason = why
    }
    @Synchronized fun suspend(why: StopReason) {
        if (state == AudioState.DISABLED) return
        generation++
        state = AudioState.SUSPENDED
        reason = why
    }
    @Synchronized fun disable(why: StopReason = StopReason.USER_DISABLED) {
        directPreview = null
        generation++
        state = AudioState.DISABLED
        reason = why
    }
}

/** Fixed-capacity sample history. Single audio-worker ownership; absolute sample indices. */
class PcmRing(private val capacity: Int) {
    init { require(capacity > 0) }
    private val data = FloatArray(capacity)
    var endSample = 0L
        private set
    private var size = 0
    val firstSample: Long get() = endSample - size
    fun append(frame: FloatArray) {
        for (value in frame) {
            data[(endSample % capacity).toInt()] = value
            endSample++
            if (size < capacity) size++
        }
    }
    /** Refuses missing/truncated history instead of silently returning a partial command. */
    fun copyFrom(start: Long, destination: FloatArray): Int? {
        if (start < firstSample || start > endSample) return null
        val count = endSample - start
        if (count > destination.size) return null
        for (i in 0 until count.toInt()) destination[i] = data[((start + i) % capacity).toInt()]
        return count.toInt()
    }
    fun clear() { data.fill(0f); size = 0 }
}
