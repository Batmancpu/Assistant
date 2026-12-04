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
    private val completed: () -> Unit = {}
) {
    private var dialog: AlertDialog? = null
    private var operation: Operation? = null
    private val store = WakeCalibrationStore(activity)
    private var lastDiagnostics = "Voice training: not run in this activity"
    private class Operation {
        val cancelled = AtomicBoolean(false)
        val recorder = AtomicReference<AudioRecord?>()
    }
    private data class Counts(var samples: Int = 0, var attempts: Int = 0, var hits: Int = 0,
        var rejected: Int = 0, var silentFrames: Long = 0, var frames: Long = 0) {
        fun summary() = "Voice training: samples $samples/30; utterances $attempts; baseline KWS hits $hits; rejected $rejected; audio frames $frames; quiet frames $silentFrames"
    }

    fun diagnostics() = lastDiagnostics

    fun begin() {
        if (!allowed() || operation != null) return
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            report("Microphone permission is required"); return
        }
        val run = WakeCalibration()
        val work = Operation()
        operation = work
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 30 }
        val counter = TextView(activity).apply { text = "0 of 30 samples"; textSize = 15f }
        val prompt = TextView(activity).apply { text = run.prompt; textSize = 23f; setPadding(0, 16, 0, 16) }
        val state = TextView(activity).apply {
            text = "Preparing models and microphone…"; textSize = 17f
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val heard = TextView(activity).apply { textSize = 16f; text = "Heard: —"; setPadding(0, 16, 0, 8) }
        val explanation = TextView(activity).apply {
            text = "Say one phrase, pause briefly, then follow the next prompt. The microphone stays open during training. What Friday hears is shown only here; nothing is saved or sent."
        }
        listOf(progress, counter, prompt, state, heard, explanation).forEach { body.addView(it) }
        dialog = AlertDialog.Builder(activity).setTitle("Teach Hey Friday").setView(body)
            .setNegativeButton("Stop") { _, _ -> cancel() }.create()
        dialog?.setOnCancelListener { cancel() }
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog?.show()
        fun update(message: String, transcription: String?, index: Int, nextPrompt: String, counts: String) {
            activity.runOnUiThread {
                if (operation !== work || work.cancelled.get() || !allowed()) return@runOnUiThread
                lastDiagnostics = counts
                counter.text = "$index of 30 samples"
                progress.progress = index
                prompt.text = nextPrompt
                state.text = message
                // Volatile, bounded display only; never included in status/report or persistence.
                if (transcription != null) heard.text = "Heard: " + transcription.take(160).ifBlank { "No speech recognized" }
            }
        }
        Thread({
            val counts = Counts()
            var finished = false
            var message = "Training stopped"
            try {
                message = capture(work, run, counts, ::update)
                if (run.finished && !work.cancelled.get()) {
                    val threshold = run.eligibleThreshold()
                    if (threshold != null) store.save(threshold)
                    message = if (threshold == null) "Training completed. Existing sensitivity retained." else "Training completed. Wake sensitivity updated."
                    finished = true
                }
            } catch (_: Exception) { message = "Training could not finish. Check microphone and retry." }
            catch (_: LinkageError) { message = "Recognition runtime unavailable" }
            finally {
                val summary = counts.summary()
                val done = finished
                val result = message
                activity.runOnUiThread {
                    if (operation !== work) return@runOnUiThread
                    operation = null
                    lastDiagnostics = summary
                    if (work.cancelled.get() || !allowed()) return@runOnUiThread
                    heard.text = ""
                    dialog?.dismiss(); dialog = null
                    report(result)
                    if (done) completed()
                }
            }
        }, "friday-live-training").start()
    }

    private fun capture(work: Operation, run: WakeCalibration, counts: Counts,
        update: (String, String?, Int, String, String) -> Unit): String {
        val model = locateModel() ?: return "Wake model unavailable"
        val asr = locateAsr() ?: return "Speech model unavailable"
        val audio = activity.getSystemService(AudioManager::class.java) ?: return "Audio manager unavailable"
        if (audio.mode != AudioManager.MODE_NORMAL) return "Microphone busy"
        var lease = MicrophoneLease.acquire(activity)
        val waitUntil = SystemClock.elapsedRealtime() + 2500L
        while (lease == null && !work.cancelled.get() && SystemClock.elapsedRealtime() < waitUntil) {
            Thread.sleep(50)
            lease = MicrophoneLease.acquire(activity)
        }
        if (lease == null) return "Microphone busy. Stop other recording and try again."
        val pcm = ShortArray(320)
        val frame = FloatArray(320)
        val preRoll = ArrayDeque<FloatArray>()
        val detectors = mutableListOf<StreamingKeyword>()
        var speech: StreamingSpeech? = null
        try {
            lease.use {
                if (work.cancelled.get()) return "Training stopped"
                val recognizer = StreamingSpeech(asr)
                speech = recognizer
                for (threshold in WakeThresholds.candidates) {
                    if (work.cancelled.get()) return "Training stopped"
                    detectors.add(StreamingKeyword(model, threshold))
                }
                val buffer = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (buffer <= 0) return "Microphone format unavailable"
                val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(16_000, buffer))
                work.recorder.set(mic)
                try {
                    if (mic.state != AudioRecord.STATE_INITIALIZED || work.cancelled.get()) return "Microphone not ready"
                    mic.startRecording()
                    if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) return "Microphone not recording"
                    update("Ready — speak now", "", run.index, run.prompt, counts.summary())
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
                        samples = 0; voiced = 0; quiet = 0; peak = 0f; clipped = 0
                        hits = BooleanArray(detectors.size); active = false
                    }
                    while (!work.cancelled.get() && !run.finished && SystemClock.elapsedRealtime() < deadline) {
                        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
                            audio.mode != AudioManager.MODE_NORMAL || mic.activeRecordingConfiguration?.isClientSilenced == true) return "Microphone permission or access interrupted"
                        var filled = 0
                        while (filled < pcm.size && !work.cancelled.get()) {
                            val size = mic.read(pcm, filled, pcm.size - filled, AudioRecord.READ_BLOCKING)
                            if (size <= 0) return "Microphone read interrupted"
                            filled += size
                        }
                        if (work.cancelled.get()) break
                        counts.frames++
                        var squares = 0.0
                        var framePeak = 0f
                        var frameClips = 0
                        for (i in pcm.indices) {
                            val value = pcm[i] / 32768f
                            frame[i] = value
                            squares += value * value
                            framePeak = maxOf(framePeak, abs(value))
                            if (abs(pcm[i].toInt()) >= 32760) frameClips++
                        }
                        val rms = sqrt(squares / pcm.size)
                        val speaking = rms >= maxOf(0.0035, noise * 3.0) && framePeak >= 0.012f
                        if (!speaking) counts.silentFrames++ else lastSpeech = SystemClock.elapsedRealtime()
                        if (!active && !speaking) noise = (noise * 0.97 + rms * 0.03).coerceIn(0.001, 0.03)
                        if (blockedUntilQuiet) {
                            quiet = if (speaking) 0 else quiet + 1
                            if (quiet >= 20) { blockedUntilQuiet = false; quiet = 0; update("Ready — speak now", null, run.index, run.prompt, counts.summary()) }
                            continue
                        }
                        if (!active) {
                            preRoll.addLast(frame.copyOf())
                            if (preRoll.size > 10) preRoll.removeFirst().fill(0f)
                            if (!speaking) {
                                if (SystemClock.elapsedRealtime() - lastSpeech > 45_000L) return "Training paused after no speech. Tap Start to retry."
                                continue
                            }
                            active = true; voiced = 1; peak = framePeak; clipped = frameClips
                            for (part in preRoll) { feed(part); part.fill(0f) }
                            preRoll.clear()
                            update("Listening…", null, run.index, run.prompt, counts.summary())
                            continue
                        }
                        if (speaking) { voiced++; quiet = 0 } else quiet++
                        peak = maxOf(peak, framePeak); clipped += frameClips
                        feed(frame)
                        if (samples % 3200L == 0L) update("Listening…", recognizer.text(), run.index, run.prompt, counts.summary())
                        val tooLong = samples >= 80_000L
                        if (quiet < 25 && !tooLong) continue
                        counts.attempts++
                        // Extra silence only flushes this private training sample, never execution.
                        if (!tooLong) {
                            val padding = FloatArray(320)
                            repeat(15) { feed(padding) }
                        }
                        val raw = recognizer.text().take(160)
                        val usable = !tooLong && voiced >= 8 && peak >= 0.012f &&
                            clipped <= maxOf(1L, samples / 100) &&
                            WakePracticeAcceptance.matches(run.index, raw, hits.any { it })
                        val baselineHit = hits.getOrElse(1) { false }
                        if (baselineHit) counts.hits++
                        val accepted = usable && run.record(hits.toList(), true)
                        if (accepted) counts.samples = run.index else counts.rejected++
                        val result = when {
                            tooLong -> "Too long — pause between phrases"
                            !accepted -> "Not matched — try the same phrase again"
                            baselineHit && run.index <= 25 -> "✓ Sample accepted · wake detected"
                            run.index > 25 -> "✓ Validation sample collected"
                            else -> "Sample collected · baseline wake missed"
                        }
                        update(result + if (run.finished) "" else " · say the next phrase", raw, run.index, run.prompt, counts.summary())
                        if (run.finished) break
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
            pcm.fill(0); frame.fill(0f); preRoll.forEach { it.fill(0f) }; preRoll.clear()
            detectors.forEach { try { it.close() } catch (_: Exception) {} }
            speech?.close()
        }
        return if (run.finished) "Training completed" else "Training stopped or timed out"
    }

    fun reset() {
        if (!allowed()) return
        cancel()
        try { store.reset(); report("Wake calibration reset") }
        catch (_: Exception) { report("Wake calibration could not be reset") }
    }

    fun cancel() {
        dialog?.dismiss(); dialog = null
        operation?.apply {
            cancelled.set(true)
            try { recorder.get()?.stop() } catch (_: RuntimeException) {}
        }
    }
}
