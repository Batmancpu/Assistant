package com.mangoloads.siri

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sqrt

/** One explicitly started foreground microphone session. No recording or transcript is saved. */
internal class AcousticCalibrationPanel(
    private val activity: Activity,
    private val allowed: () -> Boolean,
    private val locateModel: () -> File?,
    private val locateAsr: () -> File?,
    private val report: (String) -> Unit,
    private val completed: () -> Unit = {},
    private val released: () -> Unit = {}
) {
    private var dialog: AlertDialog? = null
    private var transcriptView: TextView? = null
    private var operation: Operation? = null
    private val store = WakeCalibrationStore(activity)
    private var lastDiagnostics = "Voice training: not run in this activity"
    private class Operation {
        val cancelled = AtomicBoolean(false)
        val recorder = AtomicReference<AudioRecord?>()
    }
    private class Counts(private val liveCheck: Boolean) {
        val stats = WakeTrainingStats()
        var silentFrames = 0L
        var frames = 0L
        var acousticSummary = "Personal acoustic candidate: not evaluated"
        var personalHits = 0
        var personalAttempts = 0
        var personalSaved = false
        fun summary() = (if (liveCheck) "Live wake check: " else "Wake calibration: ") +
            stats.summary() + "; audio frames $frames; quiet frames $silentFrames; $acousticSummary; personal live hits $personalHits/$personalAttempts"
    }

    fun diagnostics() = lastDiagnostics
    fun active() = operation != null

    fun begin(liveCheck: Boolean = false) {
        FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.TRAIN_START, liveCheck.bit(), (store.threshold() * 100).toLong())
        if (!allowed() || operation != null) return
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            report("Microphone permission is required"); return
        }
        val run = WakeCalibration(store.threshold())
        val work = Operation()
        operation = work
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = if (liveCheck) 10 else 20 }
        val counter = TextView(activity).apply { text = if (liveCheck) "0 of 10 attempts" else "Practice · 0 of 20 samples"; textSize = 15f }
        val prompt = TextView(activity).apply {
            text = if (liveCheck) "Say Hey Friday naturally" else run.prompt
            textSize = 23f; setPadding(0, 16, 0, 16)
        }
        val state = TextView(activity).apply {
            text = "Preparing models and microphone…"; textSize = 17f
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val signal = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            contentDescription = "Relative microphone activity, not a calibrated sound level"
        }
        val signalLabel = TextView(activity).apply { text = "Microphone activity"; textSize = 14f }
        val heard = TextView(activity).apply { textSize = 16f; text = "Heard: —"; setPadding(0, 16, 0, 8); isSaveEnabled = false }
        transcriptView = heard
        val lastResult = TextView(activity).apply { textSize = 16f; text = "No completed utterance yet" }
        val statistics = TextView(activity).apply { textSize = 14f; setPadding(0, 12, 0, 12) }
        val explanation = TextView(activity).apply {
            text = if (liveCheck) "Say Hey Friday ten times, pausing briefly between phrases. This checks the currently installed sensitivity and any saved personal profile without changing them. Speech text and audio are not saved."
                else "One continuous session: 20 practice samples, then 10 independent validation samples. Follow each prompt and pause briefly. Your prompted speech supplies the training label even if transcription is wrong. A personal acoustic candidate is evaluated separately. If all five held-out wake phrases and all five negative checks pass, encrypted speech features are saved for the optional background preview. No raw recording or transcript is saved."
        }
        listOf(progress, counter, prompt, state, signalLabel, signal, heard, lastResult, statistics, explanation).forEach { body.addView(it) }
        val scroll = android.widget.ScrollView(activity).apply { addView(body) }
        dialog = AlertDialog.Builder(activity).setTitle(if (liveCheck) "Live Hey Friday check" else "Teach Hey Friday").setView(scroll)
            .setNegativeButton("Stop") { _, _ -> cancel() }.create()
        dialog?.setOnCancelListener { cancel() }
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog?.show()
        fun update(message: String, transcription: String?, index: Int, nextPrompt: String, counts: String, level: Int, final: Boolean) {
            activity.runOnUiThread {
                if (operation !== work || work.cancelled.get() || !allowed()) return@runOnUiThread
                lastDiagnostics = counts
                if (liveCheck) {
                    counter.text = "$index of 10 attempts"
                    progress.max = 10; progress.progress = index
                } else if (index < 20) {
                    counter.text = "Practice · $index of 20 samples"
                    progress.max = 20; progress.progress = index
                } else {
                    counter.text = "Validation · ${index - 20} of 10 samples"
                    progress.max = 10; progress.progress = index - 20
                }
                prompt.text = nextPrompt
                signal.progress = level.coerceIn(0, 100)
                statistics.text = counts
                state.text = if (final) "Ready — pause briefly, then follow the prompt" else message
                if (final) lastResult.text = message
                // Volatile, bounded display only; never included in status/report or persistence.
                if (transcription != null) heard.text = (if (final) "Final: " else "Heard: ") +
                    transcription.take(160).ifBlank { if (final) "No speech recognized" else "—" }
            }
        }
        Thread({
            val counts = Counts(liveCheck)
            var finished = false
            var message = "Training stopped"
            try {
                message = capture(work, run, counts, liveCheck, ::update)
                if (!liveCheck && run.finished && !work.cancelled.get()) {
                    val threshold = run.eligibleThreshold()
                    if (threshold != null) store.save(threshold)
                    finished = counts.personalSaved || run.validated(threshold ?: store.threshold())
                    message = (if (finished) "Wake validation passed." else "Samples completed, but wake validation did not pass. Retry training.") + "\n" + counts.acousticSummary
                }
            } catch (e: Exception) { FridayTrace.exception(activity, TraceSource.TRAINING, e, 1L); message = "Training could not finish. Check microphone and retry." }
            catch (e: LinkageError) { FridayTrace.exception(activity, TraceSource.TRAINING, e, 1L); message = "Recognition runtime unavailable" }
            finally {
                FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.TRAIN_FINISH, counts.stats.attempts.toLong(), counts.stats.samples.toLong(), counts.stats.positiveHits.toLong(), counts.stats.positiveMisses.toLong(), counts.frames, counts.silentFrames, (finished || liveCheck && counts.stats.attempts >= 10).bit())
                val summary = counts.summary()
                val done = finished
                val result = message
                activity.runOnUiThread {
                    if (operation !== work) return@runOnUiThread
                    operation = null
                    lastDiagnostics = summary
                    if (work.cancelled.get() || !allowed()) { released(); return@runOnUiThread }
                    heard.text = ""
                    transcriptView = null
                    dialog?.dismiss(); dialog = null
                    report(if (liveCheck) "$result · wake hits ${counts.stats.positiveHits}/${counts.stats.positiveAttempts}; ASR matches ${counts.stats.asrMatches}" else result)
                    if (done) completed()
                    released()
                }
            }
        }, "friday-live-training").start()
    }

    private fun capture(work: Operation, run: WakeCalibration, counts: Counts, liveCheck: Boolean,
        update: (String, String?, Int, String, String, Int, Boolean) -> Unit): String {
        fun done() = if (liveCheck) counts.stats.attempts >= 10 else run.finished
        fun index() = if (liveCheck) counts.stats.attempts else run.index
        fun prompt() = if (liveCheck) "Say Hey Friday naturally" else run.prompt
        fun show(message: String, transcription: String? = null, level: Int = 0, final: Boolean = false) {
            update(message, transcription, index(), prompt(), counts.summary(), level, final)
        }
        val model = locateModel() ?: return "Wake model unavailable"
        val asr = locateAsr() ?: return "Speech model unavailable"
        val audio = activity.getSystemService(AudioManager::class.java) ?: return "Audio manager unavailable"
        if (audio.mode != AudioManager.MODE_NORMAL) return "Microphone busy"
        val capturePath = if (liveCheck) CapturePath.GUIDED_CHECK else CapturePath.PRACTICE
        var lease = MicrophoneLease.acquire(activity, capturePath)
        val waitUntil = SystemClock.elapsedRealtime() + 2500L
        while (lease == null && !work.cancelled.get() && SystemClock.elapsedRealtime() < waitUntil) {
            Thread.sleep(50)
            lease = MicrophoneLease.acquire(activity, capturePath)
        }
        FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.LEASE, (lease != null).bit())
        if (lease == null) return "Microphone busy. Stop other recording and try again."
        val pcm = ShortArray(320)
        val frame = FloatArray(320)
        val signal = CaptureSignal()
        val preRoll = ArrayDeque<FloatArray>()
        val detectors = mutableListOf<StreamingKeyword>()
        val personal = PersonalWakeTrial()
        val savedProfile = if (liveCheck) PersonalWakeStore(activity).load() else null
        if (liveCheck) counts.acousticSummary = if (savedProfile != null) "Personal profile loaded" else "No validated personal profile"
        val features = ArrayList<FloatArray>(150)
        var speech: StreamingSpeech? = null
        try {
            lease.use { activeLease ->
                if (work.cancelled.get() || !activeLease.receiptCurrent()) return "Training stopped"
                val init = SystemClock.elapsedRealtime()
                val recognizer = StreamingSpeech(asr)
                speech = recognizer
                val thresholds = if (liveCheck) listOf(WakeThresholds.candidates[run.currentIndex]) else WakeThresholds.candidates
                for (threshold in thresholds) {
                    if (work.cancelled.get() || !activeLease.isCurrent()) return "Training stopped"
                    detectors.add(StreamingKeyword(model, threshold))
                }
                FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.MODEL_INIT, SystemClock.elapsedRealtime() - init)
                val controlPassed = AcousticControl.check(activity, TraceSource.TRAINING, recognizer, detectors)
                val buffer = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (buffer <= 0) return "Microphone format unavailable"
                val mic = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(16_000, buffer))
                work.recorder.set(mic)
                try {
                    if (mic.state != AudioRecord.STATE_INITIALIZED || work.cancelled.get()) return "Microphone not ready"
                    mic.startRecording()
                    if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) return "Microphone not recording"
                    FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.MIC_READY, maxOf(16_000, buffer).toLong(), MediaRecorder.AudioSource.MIC.toLong(), (mic.activeRecordingConfiguration?.isClientSilenced == true).bit())
                    show(if (controlPassed) "Ready — speak now" else "Speech control did not fully match — testing live audio", "")
                    var noise = 0.003
                    var active = false
                    var samples = 0L
                    var voiced = 0
                    var quiet = 0
                    var peak = 0f
                    var clipped = 0
                    var blockedUntilQuiet = false
                    var hits = BooleanArray(detectors.size)
                    val deadline = SystemClock.elapsedRealtime() + 5 * 60_000L
                    var lastSpeech = SystemClock.elapsedRealtime()
                    fun feed(values: FloatArray) {
                        recognizer.accept(values)
                        detectors.forEachIndexed { i, detector ->
                            if (!hits[i] && detector.accept(values, samples) != null) hits[i] = true
                        }
                        samples += values.size
                    }
                    fun restart() {
                        recognizer.nextUtterance()
                        detectors.forEach { it.nextUtterance() }
                        features.forEach { it.fill(0f) }; features.clear()
                        samples = 0; voiced = 0; quiet = 0; peak = 0f; clipped = 0
                        hits = BooleanArray(detectors.size); active = false
                    }
                    val reads = PcmReadPolicy(pcm.size)
                    while (!work.cancelled.get() && activeLease.isCurrent() && !done() && SystemClock.elapsedRealtime() < deadline) {
                        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
                            audio.mode != AudioManager.MODE_NORMAL || mic.activeRecordingConfiguration?.isClientSilenced == true) return "Microphone permission or access interrupted"
                        while (!work.cancelled.get() && activeLease.isCurrent()) {
                            if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
                                audio.mode != AudioManager.MODE_NORMAL || mic.activeRecordingConfiguration?.isClientSilenced == true)
                                return "Microphone permission or access interrupted"
                            val size = mic.read(pcm, reads.filled, pcm.size - reads.filled, AudioRecord.READ_NON_BLOCKING)
                            if (size < 0) FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.AUDIO_READ_ERROR, size.toLong())
                            when (reads.accept(size)) {
                                PcmReadPolicy.Result.FRAME -> break
                                PcmReadPolicy.Result.MORE -> Unit
                                PcmReadPolicy.Result.WAIT -> Thread.sleep(8)
                                PcmReadPolicy.Result.DEAD -> return "Microphone disconnected. Start a fresh session."
                                PcmReadPolicy.Result.STALLED -> return "Microphone stopped providing audio. Try again."
                                PcmReadPolicy.Result.ERROR -> return "Microphone read interrupted"
                            }
                        }
                        if (work.cancelled.get()) break
                        counts.frames++
                        signal.observe(pcm)
                        var squares = 0.0
                        var framePeak = 0f
                        var frameClips = 0
                        Pcm16FrameConverter.convert(pcm, frame)
                        for (i in pcm.indices) {
                            val value = frame[i]
                            squares += value * value
                            framePeak = maxOf(framePeak, abs(value))
                            if (abs(pcm[i].toInt()) >= 32760) frameClips++
                        }
                        val rms = sqrt(squares / pcm.size)
                        val level = (framePeak * 400f).toInt().coerceIn(0, 100)
                        val speaking = rms >= maxOf(0.0035, noise * 3.0) && framePeak >= 0.012f
                        if (!speaking) counts.silentFrames++ else lastSpeech = SystemClock.elapsedRealtime()
                        if (!active && !speaking) noise = (noise * 0.97 + rms * 0.03).coerceIn(0.001, 0.03)
                        if (blockedUntilQuiet) {
                            quiet = if (speaking) 0 else quiet + 1
                            if (quiet >= 20) { blockedUntilQuiet = false; quiet = 0; show("Ready — speak now", level = level) }
                            continue
                        }
                        if (!active) {
                            preRoll.addLast(frame.copyOf())
                            if (preRoll.size > 10) preRoll.removeFirst().fill(0f)
                            if (!speaking) {
                                if (counts.frames % 5L == 0L) show("Ready — speak now", level = level)
                                if (SystemClock.elapsedRealtime() - lastSpeech > 45_000L) return "Training paused after no speech. Tap Start to retry."
                                continue
                            }
                            active = true; voiced = 1; peak = framePeak; clipped = frameClips
                            if (!liveCheck || savedProfile != null) features.add(PersonalWakeTrial.feature(frame))
                            for (part in preRoll) { feed(part); part.fill(0f) }
                            preRoll.clear()
                            show("Listening…", "", level)
                            continue
                        }
                        if (speaking) { voiced++; quiet = 0 } else quiet++
                        peak = maxOf(peak, framePeak); clipped += frameClips
                        if ((!liveCheck || savedProfile != null) && features.size < PersonalWakeTrial.MAX_FRAMES) features.add(PersonalWakeTrial.feature(frame))
                        feed(frame)
                        if (samples % 3200L == 0L) show("Listening…", recognizer.text(), level)
                        val tooLong = samples >= 80_000L
                        if (quiet < 25 && !tooLong) continue
                        val capturedSamples = samples
                        // Extra silence only flushes this private training sample, never execution.
                        if (!tooLong) {
                            val padding = FloatArray(320)
                            repeat(40) { feed(padding) }
                            recognizer.finishTrainingInput()
                            detectors.forEachIndexed { i, detector -> if (!hits[i]) hits[i] = detector.finishTrainingInput() }
                        }
                        val raw = recognizer.text().take(160)
                        val promptedIndex = if (liveCheck) 0 else run.index
                        val positive = liveCheck || promptedIndex < 25
                        val asrMatched = WakePracticeAcceptance.matches(promptedIndex, raw, false)
                        val wakeHit = hits.getOrElse(if (liveCheck) 0 else run.currentIndex) { false }
                        val quality = !tooLong && voiced >= 8 && peak >= 0.012f &&
                            clipped <= maxOf(1L, capturedSamples / 100)
                        val usable = if (liveCheck) quality else WakePracticeAcceptance.collect(promptedIndex, raw, quality)
                        val accepted = if (liveCheck) usable else usable && run.record(hits.toList(), true)
                        if (liveCheck && savedProfile != null) {
                            counts.personalAttempts++
                            if (quality && savedProfile.matches(features.take((features.size - quiet).coerceAtLeast(0)))) counts.personalHits++
                        }
                        if (!liveCheck && accepted) {
                            personal.observe(promptedIndex, features.take((features.size - quiet).coerceAtLeast(0)))
                            counts.acousticSummary = personal.summary()
                        }
                        FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.SIGNAL, *signal.values())
                        counts.stats.observe(positive, wakeHit, asrMatched, accepted)
                        var mask = 0L
                        hits.forEachIndexed { i, hit -> if (hit) mask = mask or (1L shl i) }
                        FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.TRAIN_SAMPLE, counts.stats.attempts.toLong(), positive.bit(), wakeHit.bit(), asrMatched.bit(), quality.bit(), accepted.bit(), mask)
                        val result = when {
                            tooLong -> "Too long — pause between phrases"
                            !quality -> "Audio quality insufficient · wake ${if (wakeHit) "detected" else "not detected"}"
                            !positive -> "Negative prompt · wake ${if (wakeHit) "detected (false activation)" else "not detected"}"
                            wakeHit -> "Wake detected · ASR ${if (asrMatched) "matched" else "did not match"}"
                            else -> "Wake not detected · ASR ${if (asrMatched) "matched" else "did not match"}"
                        }
                        show(result + if (!liveCheck) (if (accepted) " · sample collected" else " · repeat this prompt") else if (savedProfile != null) " · personal hits ${counts.personalHits}/${counts.personalAttempts}" else "", raw, final = true)
                        if (done()) {
                            if (!liveCheck) synchronized(work) {
                                if (!work.cancelled.get() && activeLease.isCurrent()) {
                                    val profile = personal.validatedProfile()
                                    if (profile != null) profile.use {
                                        try {
                                            PersonalWakeStore(activity).save(it) { work.cancelled.get() || !activeLease.isCurrent() }
                                            counts.personalSaved = true
                                            counts.acousticSummary += "; personal profile saved and verified"
                                        } catch (_: Exception) {
                                            counts.acousticSummary += "; profile save failed or was cancelled; previous profile retained"
                                        }
                                    } else counts.acousticSummary += "; comparison inconclusive or failed; previous profile retained"
                                }
                            }
                            break
                        }
                        restart()
                        if (tooLong) blockedUntilQuiet = true
                    }
                } finally {
                    work.recorder.set(null)
                    try { mic.stop() } catch (_: RuntimeException) {}
                    mic.release()
                }
            }
        } finally {
            FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.SIGNAL, *signal.values())
            features.forEach { it.fill(0f) }; features.clear(); personal.close(); savedProfile?.close()
            pcm.fill(0); frame.fill(0f); preRoll.forEach { it.fill(0f) }; preRoll.clear()
            detectors.forEach { FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.KWS_SUMMARY, *it.traceValues()); try { it.close() } catch (_: Exception) {} }
            speech?.let { FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.ASR_SUMMARY, *it.traceValues()) }
            speech?.close()
        }
        return if (done()) { if (liveCheck) "Live check complete" else "Training completed" } else if (liveCheck) "Live check stopped or timed out" else "Training stopped or timed out"
    }

    fun reset() {
        if (!allowed()) return
        cancel()
        try { store.reset(); PersonalWakeStore(activity).reset(); report("Wake calibration and personal profile reset") }
        catch (_: Exception) { report("Wake calibration could not be reset") }
    }

    fun cancel() {
        transcriptView?.text = ""
        transcriptView = null
        dialog?.dismiss(); dialog = null
        operation?.apply {
            FridayTrace.event(activity, TraceSource.TRAINING, TraceEvent.STOP_REQUEST)
            synchronized(this) { cancelled.set(true) }
            // Non-blocking reads notice cancellation; the worker owns stop/release.
        }
    }
}
