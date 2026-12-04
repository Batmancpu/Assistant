package com.mangoloads.siri

import android.app.Activity
import android.app.AlertDialog
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.view.WindowManager
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

internal class AcousticCalibrationPanel(
    private val activity: Activity,
    private val allowed: () -> Boolean,
    private val locateModel: () -> File?,
    private val report: (String) -> Unit,
    private val completed: () -> Unit = {}
) {
    private var trials: WakeCalibration? = null
    private var dialog: AlertDialog? = null
    private var operation: Operation? = null
    private var recordingLabel: android.widget.TextView? = null
    private val store = WakeCalibrationStore(activity)

    private class Operation {
        val cancelled = AtomicBoolean(false)
        val recorder = AtomicReference<AudioRecord?>()
    }

    fun begin() {
        if (!allowed() || operation != null || trials != null) return
        val run = WakeCalibration()
        trials = run
        showStep(run)
    }

    fun reset() {
        if (!allowed()) return
        cancel()
        try { store.reset(); report("Wake calibration reset") }
        catch (_: Exception) { report("Wake calibration could not be reset") }
    }

    private fun showStep(run: WakeCalibration) {
        if (!allowed() || trials !== run) return
        dialog = AlertDialog.Builder(activity)
            .setTitle("Teach Hey Friday · ${run.index + 1} / 30")
            .setMessage(run.prompt + ". Tap Record, wait for Recording, then speak once. The first 20 samples are practice; the last 10 check recognition and false activations. Audio is discarded after each trial.")
            .setNegativeButton("Stop") { _, _ -> cancel() }
            .setPositiveButton("Record") { _, _ -> record(run) }
            .create()
        dialog?.setOnCancelListener { cancel() }
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog?.show()
    }

    private fun record(run: WakeCalibration) {
        if (!allowed() || trials !== run || operation != null) return
        val work = Operation()
        operation = work
        val body = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            addView(android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 30; progress = run.index })
            recordingLabel = android.widget.TextView(activity).apply {
                text = "Preparing microphone…\n\n${run.prompt}"; textSize = 18f
                accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            addView(recordingLabel)
        }
        dialog = AlertDialog.Builder(activity).setTitle("Sample ${run.index + 1} of 30")
            .setView(body).setNegativeButton("Stop") { _, _ -> cancel() }.create()
        dialog?.setOnCancelListener { cancel() }
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog?.show()
        Thread({
            val response = try { recordAndCompare(work) } catch (_: Exception) { null } catch (_: LinkageError) { null }
            activity.runOnUiThread {
                if (operation === work) operation = null
                if (!allowed() || trials !== run || work.cancelled.get()) return@runOnUiThread
                dialog?.dismiss(); dialog = null; recordingLabel = null
                if (response == null || !run.record(response, true)) {
                    report("Sample unavailable. Stop other capture or retry with clearer audio.")
                    showStep(run)
                } else if (!run.finished) {
                    showStep(run)
                } else {
                    val result = run.eligibleThreshold()
                    trials = null
                    if (result == null) {
                        report("Training finished. Held-out trials did not justify changing sensitivity.")
                        completed()
                    } else try {
                        store.save(result)
                        report("Training finished. Device-local wake sensitivity updated. Restart any background trial.")
                        completed()
                    } catch (_: Exception) { report("Wake calibration could not be saved. Try training again.") }
                }
            }
        }, "friday-calibration").start()
    }

    private fun recordAndCompare(work: Operation): List<Boolean>? {
        val model = locateModel() ?: return null
        val audio = activity.getSystemService(AudioManager::class.java) ?: return null
        if (audio.mode != AudioManager.MODE_NORMAL) return null
        val lease = MicrophoneLease.acquire(activity) ?: return null
        val sample = FloatArray(64_000)
        val chunk = ShortArray(320)
        try {
            var peak = 0
            var clipped = 0
            lease.use {
                val buffer = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (buffer <= 0 || work.cancelled.get()) return null
                val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(6400, buffer))
                work.recorder.set(mic)
                try {
                    if (mic.state != AudioRecord.STATE_INITIALIZED || work.cancelled.get()) return null
                    mic.startRecording()
                    if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) return null
                    activity.runOnUiThread { if (operation === work && allowed()) {
                        recordingLabel?.text = "Recording — speak now\n\n${trials?.prompt.orEmpty()}"
                        report("Recording wake trial")
                    } }
                    var cursor = 0
                    while (cursor < sample.size && !work.cancelled.get()) {
                        if (audio.mode != AudioManager.MODE_NORMAL || mic.activeRecordingConfiguration?.isClientSilenced == true) return null
                        val size = mic.read(chunk, 0, minOf(chunk.size, sample.size - cursor), AudioRecord.READ_BLOCKING)
                        if (size <= 0) return null
                        for (i in 0 until size) {
                            val amplitude = abs(chunk[i].toInt())
                            peak = maxOf(peak, amplitude)
                            if (amplitude >= 32760) clipped++
                            sample[cursor++] = chunk[i] / 32768f
                        }
                    }
                } finally {
                    work.recorder.set(null)
                    try { mic.stop() } catch (_: RuntimeException) { }
                    mic.release()
                }
            }
            if (work.cancelled.get() || peak < 250 || clipped > sample.size / 100) return null
            val frame = FloatArray(320)
            return try {
                WakeThresholds.candidates.map { threshold ->
                    if (work.cancelled.get()) return null
                    StreamingKeyword(model, threshold).use { detector ->
                        var detected = false
                        for (i in sample.indices step frame.size) {
                            if (work.cancelled.get()) return null
                            sample.copyInto(frame, 0, i, i + frame.size)
                            if (detector.accept(frame, i.toLong()) != null) { detected = true; break }
                        }
                        detected
                    }
                }
            } finally { frame.fill(0f) }
        } finally {
            sample.fill(0f)
            chunk.fill(0)
        }
    }

    fun cancel() {
        trials = null
        dialog?.dismiss()
        dialog = null
        recordingLabel = null
        operation?.apply {
            cancelled.set(true)
            try { recorder.get()?.stop() } catch (_: RuntimeException) { }
        }
    }
}
