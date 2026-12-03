package com.mangoloads.assistant

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.SystemClock
import android.os.Debug
import android.widget.*
import java.util.concurrent.atomic.AtomicBoolean

/** Foreground benchmark only. No transcript persistence or command execution. */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var button: Button
    private val running = AtomicBoolean(false)
    private val canceled = AtomicBoolean(false)
    private var visible = false
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad * 2, pad, pad)
        }
        layout.addView(TextView(this).apply { text = "Assistant · speech benchmark"; textSize = 24f })
        layout.addView(TextView(this).apply {
            text = "English only. Tap to test. No action is executed. Speak after Ready. Audio stays in memory."
            textSize = 16f
        })
        button = Button(this).apply { text = "Start listening"; setOnClickListener {
            if (running.get()) { canceled.set(true); isEnabled = false }
            else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            else start()
        } }
        layout.addView(button)
        status = TextView(this).apply { textSize = 18f; text = "Idle"; isSaveEnabled = false }
        layout.addView(status)
        setContentView(layout)
    }
    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() {
        visible = false
        canceled.set(true)
        status.text = "Idle"
        super.onStop()
    }
    private fun update(message: String) = runOnUiThread { if (visible && !canceled.get()) status.text = message }
    private fun start() {
        if (!visible || !running.compareAndSet(false, true)) return
        canceled.set(false); button.text = "Cancel"; status.text = "Loading model…"
        Thread({
            var mic: AudioRecord? = null
            try {
                val init = SystemClock.elapsedRealtime()
                StreamingSpeech(assets).use { speech ->
                    val initMs = SystemClock.elapsedRealtime() - init
                    if (canceled.get()) return@use
                    val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    require(min > 0)
                    val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
                    mic = rec
                    check(rec.state == AudioRecord.STATE_INITIALIZED)
                    if (canceled.get()) return@use
                    rec.startRecording()
                    check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    update("Ready — speak now")
                    val pcm = ShortArray(320)
                    var decodeNs = 0L
                    val deadline = SystemClock.elapsedRealtime() + 12_000
                    while (!canceled.get() && SystemClock.elapsedRealtime() < deadline) {
                        val n = rec.read(pcm, 0, pcm.size, AudioRecord.READ_BLOCKING)
                        if (n < 0) error("capture failed")
                        if (n == 0) continue
                        val samples = FloatArray(n) { pcm[it] / 32768f }
                        val t = SystemClock.elapsedRealtimeNanos()
                        speech.accept(samples)
                        val ended = speech.endpoint()
                        decodeNs += SystemClock.elapsedRealtimeNanos() - t
                        samples.fill(0f); pcm.fill(0)
                        if (ended) {
                            val final = speech.text()
                            val preview = CommandPreview.classify(final) ?: "UNSUPPORTED"
                            update("Recognized: " + final.ifBlank { "(no speech)" } +
                                "\nPreview: " + preview + "\nModel init: " + initMs +
                                " ms\nCumulative decoder work: " + (decodeNs / 1_000_000) +
                                " ms\nProcess PSS: " + (Debug.getPss() / 1024) + " MiB\nNo action executed.")
                            return@use
                        }
                    }
                    if (!canceled.get()) update("Timed out — no action executed")
                }
            } catch (_: Exception) { update("Recognition unavailable — no action executed") }
              catch (_: LinkageError) { update("Native engine unavailable — no action executed") }
            finally {
                try { if (mic?.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic?.stop() } catch (_: Exception) {}
                try { mic?.release() } finally {
                    running.set(false)
                    runOnUiThread { if (!isDestroyed) { button.text = "Start listening"; button.isEnabled = true
                        if (canceled.get()) status.text = "Idle"
                    } }
                }
            }
        }, "assistant-asr").start()
    }
}
