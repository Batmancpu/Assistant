package com.mangoloads.siri

import android.app.Activity
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

internal object VoiceCancellation {
    fun matches(raw: String): Boolean = raw.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?')
        .replace(Regex("\\s+"), " ") in setOf("cancel", "cancel that", "never mind", "stop", "hey friday cancel")
}

internal object VoiceCancelEligibility {
    fun allowed(visible: Boolean, unlocked: Boolean, enabled: Boolean, micGranted: Boolean,
                normalAudio: Boolean, currentReview: Boolean, notStopped: Boolean) =
        visible && unlocked && enabled && micGranted && normalAudio && currentReview && notStopped
}

/** A short foreground recognizer that can only invalidate the currently displayed review. */
internal class VoiceCancelMonitor(private val activity: Activity, private val model: () -> File?,
    private val currentReview: () -> Boolean) {
    private val stopped = AtomicBoolean(false)
    private val matched = AtomicBoolean(false)
    private val recorder = AtomicReference<AudioRecord?>()
    val cancelledBySpeech get() = matched.get()

    private fun eligible(audio: AudioManager, leaseCurrent: Boolean = true) = VoiceCancelEligibility.allowed(
        visible = activity.window.decorView.isShown && !activity.isFinishing && !activity.isDestroyed,
        unlocked = WakeLifecycle.awake(activity),
        enabled = FridayPower(activity).enabled,
        micGranted = activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED,
        normalAudio = audio.mode == AudioManager.MODE_NORMAL,
        currentReview = currentReview(),
        notStopped = !stopped.get() && leaseCurrent
    )

    fun start(active: (Boolean) -> Unit, cancel: () -> Unit) {
        Thread({
            try {
                listen(
                    { activity.runOnUiThread { if (!stopped.get()) active(true) } },
                    {
                        if (!stopped.get()) {
                            matched.set(true)
                            activity.runOnUiThread { if (!stopped.get()) cancel() }
                        }
                    }
                )
            } catch (_: Exception) {
                // Physical Cancel remains available.
            } catch (_: LinkageError) {
                // Physical Cancel remains available.
            } finally {
                activity.runOnUiThread { active(false) }
            }
        }, "friday-cancel-only").start()
    }

    private fun listen(onReady: () -> Unit, onMatch: () -> Unit) {
        val audio = activity.getSystemService(AudioManager::class.java) ?: return
        if (!eligible(audio)) return
        val files = model() ?: return
        val lease = MicrophoneLease.acquire(activity, CapturePath.REVIEW_CANCEL) ?: return
        lease.use {
            if (!lease.receiptCurrent() || !eligible(audio, lease.isCurrent())) return
            StreamingSpeech(files).use { engine ->
                val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (minimum <= 0 || stopped.get()) return
                val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 6400))
                recorder.set(mic)
                val shorts = ShortArray(320)
                val samples = FloatArray(320)
                val reads = PcmReadPolicy(shorts.size)
                try {
                    if (mic.state != AudioRecord.STATE_INITIALIZED || stopped.get()) return
                    mic.startRecording()
                    if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) return
                    onReady()
                    val deadline = SystemClock.elapsedRealtime() + 8_000
                    var quiet = 0
                    while (SystemClock.elapsedRealtime() < deadline && eligible(audio, lease.isCurrent())) {
                        if (mic.activeRecordingConfiguration?.isClientSilenced == true) break
                        val count = mic.read(shorts, reads.filled, shorts.size - reads.filled, AudioRecord.READ_NON_BLOCKING)
                        when (reads.accept(count)) {
                            PcmReadPolicy.Result.MORE -> continue
                            PcmReadPolicy.Result.WAIT -> { Thread.sleep(8); continue }
                            PcmReadPolicy.Result.DEAD, PcmReadPolicy.Result.STALLED, PcmReadPolicy.Result.ERROR -> break
                            PcmReadPolicy.Result.FRAME -> Unit
                        }
                        for (i in shorts.indices) samples[i] = shorts[i] / 32768f
                        engine.accept(samples)
                        quiet = if (samples.maxOf { abs(it) } < 0.012f) quiet + 20 else 0
                        if (quiet >= 180 && engine.endpoint()) {
                            val words = engine.text()
                            if (words.isNotBlank()) {
                                if (VoiceCancellation.matches(words) && eligible(audio, lease.isCurrent())) onMatch()
                                break
                            }
                        }
                    }
                } finally {
                    recorder.set(null)
                    try { mic.stop() } catch (_: RuntimeException) { }
                    mic.release()
                    samples.fill(0f)
                    shorts.fill(0)
                }
            }
        }
    }

    fun stop() {
        stopped.set(true)
        try { recorder.get()?.stop() } catch (_: RuntimeException) { }
    }
}
