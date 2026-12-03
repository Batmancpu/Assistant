package com.mangoloads.siri

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.CancellationSignal
import android.view.View
import android.view.WindowManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.widget.*
import java.util.Properties
import java.security.MessageDigest
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Foreground benchmark only. No transcript persistence, display, or action execution. */
class MainActivity : Activity() {
    companion object { private val microphoneOwner = AtomicBoolean(false) }
    private val vault by lazy {
        val manifest = assets.open("model.properties").use { it.readBytes() }
        val descriptor = Properties().apply { manifest.inputStream().use { load(it) } }
        val files = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")
        val hashes = files.associateWith { descriptor.getProperty(it) }.toMutableMap()
        for (name in listOf("NOTICE.md", "sherpa-onnx-LICENSE")) {
            val bytes = assets.open("licenses/$name").use { it.readBytes() }
            hashes[name] = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
        ModelVault(File(noBackupFilesDir, "models"), descriptor.getProperty("revision"), manifest, hashes)
    }
    private var pickedPack: Uri? = null
    private var importing = false
    private lateinit var modelButton: Button
    private lateinit var confirmationButton: Button
    private val confirmation = ManualCommandConfirmation()
    private val controls by lazy { NativeControls(this) }
    private lateinit var status: TextView
    private lateinit var button: Button
    private val gate = AudioGate()
    private val access = AppAccess()
    private var promptCancellation: CancellationSignal? = null
    private lateinit var locked: LinearLayout
    private lateinit var lockStatus: TextView
    private lateinit var content: LinearLayout
    private lateinit var about: LinearLayout
    private var visible = false // Main thread only.
    private var workerActive = false
    private var token: SessionToken? = null
    private var report = "No benchmark completed"
    private fun permitted() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val pages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun page() = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad * 2, pad, pad)
        }
        locked = page()
        locked.addView(TextView(this).apply { text = "Friday"; textSize = 24f })
        lockStatus = TextView(this).apply { text = "Unlock Friday to use the offline benchmark." }
        locked.addView(lockStatus)
        locked.addView(Button(this).apply { text = "Unlock Friday"; setOnClickListener { unlock() } })
        content = page()
        about = page()
        val layout = content
        layout.addView(TextView(this).apply { text = "Friday · audio benchmark"; textSize = 24f })
        layout.addView(TextView(this).apply {
            text = "English only. Tap to test, then speak after Ready. Review the matched command and tap to request the handoff. Voice alone cannot execute it."
            textSize = 16f
        })
        button = Button(this).apply { text = "Start listening"; setOnClickListener {
            if (!canUseFriday()) return@setOnClickListener
            if (workerActive) {
                token?.let { gate.cancel(it) }; status.text = "Cancelling"; isEnabled = false
            } else if (!permitted()) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            } else start()
        } }
        layout.addView(button)
        modelButton = Button(this).apply {
            setOnClickListener {
                if (!canUseFriday() || importing || workerActive || vault.installed() != null) return@setOnClickListener
                val selected = pickedPack
                if (selected == null) {
                    val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                    try {
                        startActivityForResult(picker, 201)
                    } catch (_: android.content.ActivityNotFoundException) {
                        status.text = "Android file picker unavailable"
                    }
                } else {
                    importModel(selected)
                }
            }
        }
        layout.addView(modelButton)
        status = TextView(this).apply { textSize = 18f; text = "Idle"; isSaveEnabled = false }
        layout.addView(status)
        confirmationButton = Button(this).apply {
            visibility = View.GONE
            setOnClickListener {
                val command = confirmation.consume(SystemClock.elapsedRealtime(), canUseFriday(), gate::current)
                hideConfirmation()
                if (command != null) {
                    status.text = controls.request(command)
                    Toast.makeText(this@MainActivity, status.text, Toast.LENGTH_SHORT).show()
                }
            }
        }
        layout.addView(confirmationButton)
        layout.addView(Button(this).apply {
            text = "Copy diagnostic report"
            setOnClickListener {
                if (!canUseFriday()) return@setOnClickListener
                val s = gate.snapshot()
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(
                    "Friday diagnostics", "Friday $buildVersion\nModel provisioned: ${vault.installed() != null}\nMicrophone permission: ${permitted()}\n" + "Engine: sherpa-onnx 2.0.3 / Zipformer 20M INT8\n" +
                    "State: ${s.state}; reason: ${s.reason}; generation: ${s.generation}\n" +
                    "Accepted previews: ${s.accepted}; rejected: ${s.rejected}\n" + report))
            }
        })
        layout.addView(Button(this).apply {
            text = "About Friday"
            setOnClickListener {
                if (canUseFriday()) {
                    hideConfirmation()
                    gate.disable(StopReason.LIFECYCLE)
                    content.visibility = View.GONE
                    about.visibility = View.VISIBLE
                }
            }
        })
        about.addView(TextView(this).apply { text = "About Friday"; textSize = 24f })
        about.addView(TextView(this).apply {
            text = "Version $buildVersion\nDeveloper Mangaloads\nOffline, with no telemetry.\n" +
                "Speech model: English streaming Zipformer 20M INT8 (sherpa-onnx 2.0.3).\n" +
                "Developer website pending."
        })
        about.addView(Button(this).apply {
            text = "Open project in browser"
            setOnClickListener {
                if (canUseFriday()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Batmancpu/Assistant")))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(this@MainActivity, "No browser available", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })
        about.addView(Button(this).apply {
            text = "Source and license notices"
            setOnClickListener {
                if (canUseFriday()) {
                    val notice = assets.open("licenses/NOTICE.md").bufferedReader().use { it.readText() }
                    val dialog = android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Source and license notices").setMessage(notice)
                        .setPositiveButton("Close", null).create()
                    noticeDialog = dialog
                    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    dialog.show()
                }
            }
        })
        about.addView(Button(this).apply {
            text = "Back to benchmark"
            setOnClickListener { if (canUseFriday()) renderAccess() }
        })
        pages.addView(locked)
        pages.addView(content)
        pages.addView(about)
        setContentView(ScrollView(this).apply { addView(pages) })
        renderAccess()
    }

    private var noticeDialog: android.app.AlertDialog? = null

    private val buildVersion: String
        get() = packageManager.getPackageInfo(packageName, 0).let { "${it.versionName} (${it.longVersionCode})" }

    private fun renderAccess() {
        locked.visibility = if (access.unlocked) View.GONE else View.VISIBLE
        content.visibility = if (access.unlocked) View.VISIBLE else View.GONE
        about.visibility = View.GONE
        if (access.unlocked) renderModel()
    }

    @Deprecated("Platform Activity callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 201 && resultCode == RESULT_OK) {
            pickedPack = data?.data?.takeIf { it.scheme == "content" }
            if (canUseFriday()) renderModel()
        }
    }

    private fun renderModel() {
        val ready = vault.installed() != null
        modelButton.visibility = if (ready) View.GONE else View.VISIBLE
        modelButton.isEnabled = !importing
        modelButton.text = when {
            importing -> "Checking model pack…"
            pickedPack != null -> "Install selected model pack"
            else -> "Choose offline model pack"
        }
        if (!workerActive) button.isEnabled = ready && !importing
    }

    private fun importModel(uri: Uri) {
        pickedPack = null
        importing = true
        renderModel()
        Thread({
            val message = try {
                val input = contentResolver.openInputStream(uri) ?: error("Model file unavailable")
                input.use {
                    vault.install(it) { model ->
                        StreamingSpeech(model).use { engine ->
                            val silence = FloatArray(320)
                            repeat(50) { engine.accept(silence) }
                        }
                    }
                }
                "Model ready"
            } catch (_: Exception) {
                "Model pack rejected or unavailable"
            } catch (_: LinkageError) {
                "Native model runtime unavailable"
            }
            runOnUiThread {
                importing = false
                if (!isDestroyed && canUseFriday()) {
                    status.text = message
                    renderModel()
                }
            }
        }, "friday-model-import").start()
    }

    private fun canUseFriday() = visible && access.unlocked &&
        getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false

    private fun unlock() {
        if (!visible || getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false) return
        val manager = getSystemService(BiometricManager::class.java)
        when (manager?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                lockStatus.text = "Enroll a strong biometric in Android Settings to unlock Friday."
                return
            }
            else -> {
                lockStatus.text = "Strong biometrics are unavailable. Check Android Settings and try again."
                return
            }
        }
        val attempt = access.begin() ?: return
        val cancellation = CancellationSignal()
        promptCancellation = cancellation
        val prompt = BiometricPrompt.Builder(this)
            .setTitle("Unlock Friday")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButton("Cancel", mainExecutor) { _, _ ->
                if (access.finish(attempt, false)) lockStatus.text = "Unlock cancelled."
            }
            .build()
        prompt.authenticate(cancellation, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val safe = visible && getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
                if (access.finish(attempt, safe)) {
                    promptCancellation = null
                    renderAccess()
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (access.finish(attempt, false)) {
                    promptCancellation = null
                    lockStatus.text = errString
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        visible = true
    }

    private fun hideConfirmation() {
        confirmation.cancel()
        confirmationButton.visibility = View.GONE
    }

    override fun onPause() {
        hideConfirmation()
        visible = false
        access.lock()
        promptCancellation?.cancel()
        promptCancellation = null
        noticeDialog?.dismiss()
        noticeDialog = null
        gate.disable(StopReason.LIFECYCLE)
        status.text = "Idle"
        lockStatus.text = "Unlock Friday to use the offline benchmark."
        renderAccess()
        super.onPause()
    }
    private fun update(t: SessionToken, message: String) = runOnUiThread {
        if (canUseFriday() && gate.current(t)) status.text = message
    }
    private fun callMode(manager: AudioManager) = manager.mode == AudioManager.MODE_IN_CALL || manager.mode == AudioManager.MODE_IN_COMMUNICATION || manager.mode == AudioManager.MODE_RINGTONE
    private fun start() {
        if (!canUseFriday() || workerActive || !permitted()) return
        hideConfirmation()
        val model = vault.installed() ?: return
        val manager = getSystemService(AudioManager::class.java) ?: run { status.text = "Audio manager unavailable"; return }
        gate.enable(true)
        val t = gate.activate() ?: return
        if (!microphoneOwner.compareAndSet(false, true)) {
            gate.cancel(t); status.text = "Previous capture is still releasing"; return
        }
        token = t; workerActive = true; button.text = "Cancel"; status.text = "Loading model…"
        Thread({
            var mic: AudioRecord? = null
            var speech: StreamingAsr? = null
            val pcm = ShortArray(320)
            val samples = FloatArray(320)
            var callback: AudioManager.AudioRecordingCallback? = null
            var modeListener: AudioManager.OnModeChangedListener? = null
            var initMs = 0L
            var decodeNs = 0L
            var captured = 0L
            var outcome = "Cancelled"
            var preview: RecognitionPreview? = null
            val cpuStart = SystemClock.currentThreadTimeMillis()
            var pss = 0L
            try {
                if (callMode(manager)) { gate.suspend(StopReason.MIC_BUSY); outcome = "Microphone busy"; return@Thread }
                val init = SystemClock.elapsedRealtime()
                val engine = StreamingSpeech(model)
                speech = engine
                initMs = SystemClock.elapsedRealtime() - init
                if (!gate.current(t) || !permitted()) return@Thread
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                require(min > 0)
                val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
                mic = rec
                check(rec.state == AudioRecord.STATE_INITIALIZED)
                val recordingCallback = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                        if (gate.current(t) && configs.any { it.isClientSilenced }) gate.suspend(StopReason.MIC_BUSY)
                    }
                }
                callback = recordingCallback
                rec.registerAudioRecordingCallback(mainExecutor, recordingCallback)
                val listener = AudioManager.OnModeChangedListener { mode ->
                    if (gate.current(t) && (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE)) gate.suspend(StopReason.MIC_BUSY)
                }
                modeListener = listener
                manager.addOnModeChangedListener(mainExecutor, listener)
                if (!gate.current(t) || !permitted() || callMode(manager)) {
                    gate.suspend(StopReason.MIC_BUSY); return@Thread
                }
                rec.startRecording()
                check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                if (!gate.capturing(t)) return@Thread
                update(t, "Ready — speak now")
                val deadline = SystemClock.elapsedRealtime() + 12_000
                var filled = 0
                while (gate.current(t) && SystemClock.elapsedRealtime() < deadline) {
                    if (!permitted()) { gate.suspend(StopReason.PERMISSION); break }
                    val n = rec.read(pcm, filled, pcm.size - filled, AudioRecord.READ_NON_BLOCKING)
                    if (n < 0) error("capture failed")
                    if (n == 0) { Thread.sleep(8); continue }
                    filled += n
                    if (filled != pcm.size) continue
                    if (!gate.current(t)) break
                    for (i in pcm.indices) samples[i] = pcm[i] / 32768f
                    captured += pcm.size
                    val start = SystemClock.elapsedRealtimeNanos()
                    engine.accept(samples)
                    val ended = engine.endpoint()
                    decodeNs += SystemClock.elapsedRealtimeNanos() - start
                    pcm.fill(0); samples.fill(0f); filled = 0
                    if (ended && SystemClock.elapsedRealtime() < deadline && gate.finalizing(t)) {
                        // Release the microphone before final text extraction and native teardown.
                        rec.stop()
                        callback?.let { rec.unregisterAudioRecordingCallback(it) }; callback = null
                        rec.release(); mic = null
                        if (gate.current(t)) {
                            preview = gate.finish(t, engine.text())
                            outcome = if (preview == null) "No supported preview" else "Supported recognition preview"
                        }
                        break
                    }
                }
                if (gate.snapshot().state == AudioState.CAPTURING && gate.current(t)) {
                    gate.cancel(t, StopReason.TIMEOUT); outcome = "Timed out — no result"
                }
                pss = Debug.getPss()
            } catch (_: Exception) {
                gate.fail(t, StopReason.ENGINE_FAILURE); outcome = "Recognition unavailable"
            } catch (_: LinkageError) {
                gate.fail(t, StopReason.ENGINE_FAILURE); outcome = "Native engine unavailable"
            } finally {
                try { mic?.let { rec ->
                    try { if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) rec.stop() } catch (_: Exception) {}
                    try { callback?.let { rec.unregisterAudioRecordingCallback(it) } } catch (_: Exception) {}
                    try { rec.release() } catch (_: Exception) {}
                } } finally {
                    try { modeListener?.let { manager.removeOnModeChangedListener(it) } } catch (_: Exception) {}
                    pcm.fill(0); samples.fill(0f)
                    try { speech?.close() } catch (_: Exception) { gate.fail(t, StopReason.ENGINE_FAILURE) }
                    catch (_: LinkageError) { gate.fail(t, StopReason.ENGINE_FAILURE) }
                    microphoneOwner.set(false)
                    val metrics = "Outcome: " + outcome + "\nModel init ms: " + initMs +
                        "\nDecode work ms: " + decodeNs / 1_000_000 +
                        "\nCaptured samples: " + captured +
                        "\nWorker CPU ms: " + (SystemClock.currentThreadTimeMillis() - cpuStart) +
                        "\nSampled process PSS KiB: " + pss + " (not peak/total)\nNo action executed"
                    runOnUiThread {
                        workerActive = false; token = null
                        if (!isDestroyed) {
                            button.text = "Start listening"; button.isEnabled = true
                            report = metrics
                            val s = gate.snapshot()
                            if (canUseFriday()) status.text = when {
                                gate.current(t) -> {
                                    val result = preview
                                    val instruction = result?.instruction
                                    if (result != null && instruction != null) {
                                        confirmation.offer(result, SystemClock.elapsedRealtime())
                                        confirmationButton.text = instruction.label
                                        confirmationButton.visibility = View.VISIBLE
                                        confirmationButton.postDelayed({ if (gate.current(t)) hideConfirmation() }, 20_000)
                                    }
                                    (result?.let { "Preview: " + (instruction?.label ?: it.command.name) + "\n" } ?: "") + metrics
                                }
                                s.state == AudioState.ERROR || s.state == AudioState.SUSPENDED -> "Stopped: ${s.reason}"
                                else -> "Stopped — no action executed"
                            }
                        }
                    }
                }
            }
        }, "friday-asr").start()
    }
}
