Warning: truncated output (original token count: 26224)
Total output lines: 1816

package com.mangoloads.siri

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.SharedPreferences
import android.os.PowerManager
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.WindowManager
import android.view.WindowInsets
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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.*
import java.io.File

/** Local assistant surface. Setup and permission navigation remain separate from recognition authority. */
open class MainActivity : Activity() {
    private val models by lazy { WakeModelFiles(this) }
    private val vault get() = models.asr
    private val wakeVault get() = models.wake
    private var pickedPack: Uri? = null
    private var pickedWakePack: Uri? = null
    private lateinit var wakeButton: Button
    private lateinit var enrollmentButton: Button
    private var enrollment: WakeEnrollment? = null
    private val setupPrefs by lazy { getSharedPreferences("friday-guided-setup", MODE_PRIVATE) }
    private val permissions by lazy { PermissionRegistry(this) { setupPrefs.getBoolean("asked-" + it, false) } }
    private lateinit var permissionStatus: TextView
    private var requestedPermissionCode: Int? = null
    private var requestedPermissions: Set<String> = emptySet()
    private lateinit var setupPanel: LinearLayout
    private lateinit var homePanel: LinearLayout
    private lateinit var setupTitle: TextView
    private lateinit var setupDetail: TextView
    private lateinit var setupPrimary: Button
    private lateinit var setupSkip: Button
    private lateinit var setupProgress: ProgressBar
    private var pendingPermissionAction = 0
    private var pendingPermissionAt = 0L
    private var permissionInFlight = false
    private var roleNotice: String? = null
    private var setupTrainingFinished = false
    private val setupStep get() = setupPrefs.getInt("step", 0).coerceIn(0, 9)
    private fun nextSetup() { setupPrefs.edit().putInt("step", (setupStep + 1).coerceAtMost(9)).apply(); renderSetup() }
    private var importing = false
    private var asrVerified: Boolean? = null
    private var wakeVerified: Boolean? = null
    @Volatile private var modelWorkCancelled = false
    private fun readyAsr() = vault.installed()?.takeIf { asrVerified != false }
    private fun readyWake() = wakeVault.installed()?.takeIf { wakeVerified != false }
    private var bootstrapAvailable = false
    private var bootstrapStatus: String? = null
    private lateinit var modelButton: Button
    private lateinit var confirmationButton: Button
    private lateinit var interactionCard: FridayCard
    private val feedback by lazy { FridayFeedback(this) }
    private val clearLens = Runnable { cameraActivation.clearEffect() }
    private val dismissCard = Runnable {
        interactionCard.clear()
        cameraActivation.present(CardPhase.DISMISSING)
        cameraActivation.postDelayed(clearLens, 320L)
    }
    private val confirmation = ManualCommandConfirmation()
    private val communications by lazy {
        CommunicationFlow(this, { canUseFriday() && power.enabled && !thermallyLimited },
            { vault.installed()?.takeIf(vault::verify) }) { status.text = it }
    }
    private val reminders by lazy { ReminderPanel(this, ::canUseFriday) { status.text = it } }
    private val timers by lazy { TimerPanel(this, ::canUseFriday) { status.text = it } }
    private val acousticCalibration by lazy {
        AcousticCalibrationPanel(this, { canUseFriday() && power.enabled && !thermallyLimited },
            { wakeVault.installed()?.takeIf(wakeVault::verify) },
            { vault.installed()?.takeIf(vault::verify) }, { message -> status.text = message },
            { setupTrainingFinished = true; setupPrefs.edit().putBoolean("training-completed", true).apply(); renderSetup() },
            { if (canUseFriday() && !workerActive && !importing) WakeLifecycle.resume(this) })
    }
    private val hardware by lazy { HardwareActions(this) }
    private val controls by lazy { NativeControls(this) }
    private lateinit var cameraActivation: ManualActivationView
    private val power by lazy { FridayPower(this) }
    private var thermallyLimited = false
    private lateinit var powerButton: Button
    private val powerListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> powerChanged() }
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { state ->
        thermallyLimited = state >= PowerManager.THERMAL_STATUS_SEVERE
        if (thermallyLimited) suspendCapture("Listening suspended while the device cools")
        if (canUseFriday()) renderModel()
    }
    private val practiceVault by lazy { PracticeVault(this) }
    private val practiceTransfer by lazy {
        PracticeTransfer(this, practiceVault, ::canUseFriday) { status.text = it }
    }
    private lateinit var practiceButton: Button
    private lateinit var status: TextView
    private lateinit var button: Button
    private val gate = AudioGate()
    private val screenOffReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_OFF) return
            FridayTrace.event(this@MainActivity, TraceSource.APP, TraceEvent.SCREEN_OFF)
            visible = false
            practiceTransfer.pause()
            pendingPermissionAction = 0
            pendingPermissionAt = 0L
            requestedPermissionCode = null
            requestedPermissions = emptySet()
            permissionInFlight = false
            wakeStatusPoll?.let(wakeStatusHandler::removeCallbacks)
            wakeStatusPoll = null
            checkPanel.interrupt()
            modelWorkCancelled = true
            feedback.close()
            WakeLifecycle.suspend(this@MainActivity)
            suspendCapture("Phone locked")
            renderAccess()
        }
    }
    private lateinit var content: LinearLayout
    private lateinit var about: LinearLayout
    private var visible = false // Main thread only.
    private var workerActive = false
    private val checkPanel by lazy { SystemCheck(this,permissions,::openCapability,
        { importing || workerActive || acousticCalibration.active() || !canUseFriday() }, { startBackgroundTrial() }, { start() }) }
    private var token: SessionToken? = null
    private var report = "No benchmark completed"
    private val wakeStatusHandler by lazy { Handler(Looper.getMainLooper()) }
    private var wakeStatusPoll: Runnable? = null
    private fun permitted() = permissions.runtime(Manifest.permission.RECORD_AUDIO) == AccessState.GRANTED
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        FridayTrace.event(this, TraceSource.APP, TraceEvent.OPEN)
        if (!setupPrefs.getBoolean("live-training-v1", false)) {
            val edit = setupPrefs.edit().putBoolean("live-training-v1", true)
            if (setupStep >= 4) edit.putInt("step", 4).putBoolean("training-completed", false)
            edit.apply()
        }
        if (!setupPrefs.contains("welcome-seen") && setupStep > 0) setupPrefs.edit().putBoolean("welcome-seen", true).apply()
        bootstrapAvailable = assets.list("bootstrap")?.toSet()?.containsAll(listOf("asr.zip", "kws.zip")) == true
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val pages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun page() = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad * 2, pad, pad)
        }
        fun identityMark(sizeDp: Int) = ImageView(this).apply {
            val size = (sizeDp * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.ic_friday_sphere)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        content = page()
        about = page()
        val layout = content
        layout.setPadding(layout.paddingLeft, 0, layout.paddingRight, layout.paddingBottom)
        cameraActivation = ManualActivationView(this).apply {
            onActivate {
                if (canUseFriday() && !workerActive && !importing) {
                    if (permitted()) start() else requestFor(110, Manifest.permission.RECORD_AUDIO)
                }
            }
        }
        layout.addView(cameraActivation, LinearLayout.LayoutParams(-1, -2))
        interactionCard = FridayCard(this).apply { clear() }
        layout.addView(interactionCard, LinearLayout.LayoutParams(-1, -2))
        layout.addView(TextView(this).apply { text = "Friday"; textSize = 26f; setAccessibilityHeading(true) })
        layout.addView(TextView(this).apply {
            text = "Private, on-device assistance. Background timers and brightness can run hands-free; other actions may require review."
            textSize = 16f
        })
        button = Button(this).apply { text = "Start listening"; setOnClickListener {
            if (!canUseFriday() || !power.enabled || thermallyLimited) return@setOnClickListener
            if (workerActive) {
                token?.let { gate.cancel(it) }; status.text = "Cancelling"; isEnabled = false
                showCard(CardPhase.CANCELLED, "", dismiss = true)
            } else if (!permitted()) {
                requestFor(110, Manifest.permission.RECORD_AUDIO)
            } else start()
        } }
        layout.addView(button)
        modelButton = Button(this).apply {
            setOnClickListener {
                if (!canUseFriday() || !power.enabled || thermallyLimited || importing || workerActive || readyAsr() != null) return@setOnClickListener
                val selected = pickedPack
                if (selected == null) {
                    if (bootstrapAvailable) provisionBundledModels() else choosePack(201)
                } else {
                    importModel(selected)
                }
            }
        }
        layout.addView(modelButton)
        layout.addView(Button(this).apply {
            text = "Reinstall model packs"
            setOnClickListener {
                if (!canUseFriday() || workerActive || importing) return@setOnClickListener
                val dialog = android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Remove installed model files?")
                    .setMessage("Keep your downloaded ZIPs. Friday can reinstall them from the Android file picker. Practice history stays on this device.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove models") { _, _ ->
                        if (canUseFriday() && !workerActive && !importing) {
                            hideConfirmation()
                            val lease = try { MicrophoneLease.acquire(this@MainActivity) } catch (_: Exception) { null }
                            if (lease == null) {
                                status.text = "Turn Friday off and wait for the microphone to release"
                                return@setPositiveButton
                            }
                            val (asrRemoved, wakeRemoved) = lease.use { vault.reset() to wakeVault.reset() }
                            asrVerified = false; wakeVerified = false
                            status.text = if (asrRemoved && wakeRemoved) "Choose the ASR model pack to continue" else "Could not remove all model files"
                            renderModel()
                            if (bootstrapAvailable) provisionBundledModels()
                        }
                    }.create()
                noticeDialog = dialog
                dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                dialog.show()
            }
        })
        wakeButton = Button(this).apply {
            setOnClickListener {
                if (!canUseFriday() || importing || workerActive) return@setOnClickListener
                val selected = pickedWakePack
                if (readyWake() == null) {
                    if (bootstrapAvailable) provisionBundledModels()
                    else if (selected == null) choosePack(202) else importModel(selected, wake = true)
                } else beginVoiceTraining(liveCheck = true)
            }
        }
        layout.addView(wakeButton)
        layout.addView(Button(this).apply {
            text = "Start hands-free timer and brightness trial"
            setOnClickListener { startBackgroundTrial() }
        })
        layout.addView(Button(this).apply {
            text = "Stop hands-free wake trial"
            setOnClickListener {
                if (canUseFriday()) {
                    FridayTrace.event(this@MainActivity, TraceSource.WAKE, TraceEvent.STOP_REQUEST)
                    WakeLifecycle.setWanted(this@MainActivity, false)
                    WakeLifecycle.suspend(this@MainActivity)
                    status.text = "Background wake stopped. Manual listening is still available."
                }
            }
        })
        enrollmentButton = Button(this).apply {
            setOnClickListener {
                beginVoiceTraining()
            }
        }
        layout.addView(enrollmentButton)
        layout.addView(Button(this).apply {
            text = "Calibrate wake threshold"
            setOnClickListener { beginVoiceTraining() }
        })
        layout.addView(Button(this).apply {
            text = "Stop wake calibration"
            setOnClickListener { if (canUseFriday()) acousticCalibration.cancel() }
        })
        layout.addView(Button(this).apply {
            text = "Reset wake threshold and personal voice profile"
            setOnClickListener {
                if (canUseFriday()) {
                    HandsFreeTrial.revoke(this@MainActivity)
                    stopService(Intent(this@MainActivity, BackgroundWakeService::class.java))
                    getSharedPreferences("friday-controls", MODE_PRIVATE).edit().putBoolean("personal-wake-direct", false).commit()
                    setupTrainingFinished = false
                    setupPrefs.edit().putBoolean("training-completed", false).apply()
                    acousticCalibration.reset()
                }
            }
        })
        status = TextView(this).apply { textSize = 18f; text = "Idle"; isSaveEnabled = false }
        layout.addView(status)
        powerButton = Button(this).apply {
            setOnClickListener {
                if (canUseFriday()) {
                    val enable = !power.enabled
                    if (!power.setEnabled(enable)) status.text = "Could not save Friday state"
                    else if (enable && WakeLifecycle.setWanted(this@MainActivity, true)) WakeLifecycle.resume(this@MainActivity)
                }
            }
        }
        layout.addView(powerButton)
        layout.addView(Button(this).apply {
            val preferences = getSharedPreferences("friday-controls", MODE_PRIVATE)
            fun render() { text = if (preferences.getBoolean("direct-local-timers", true)) "Direct timers and brightness on" else "Direct timers and brightness off" }
            render()
            setOnClickListener {
                if (canUseFriday()) {
                    preferences.edit().putBoolean("direct-local-timers",
                        !preferences.getBoolean("direct-local-timers", true)).apply()
                    render()
                }
            }
        })
        layout.addView(Button(this).apply {
            val preferences = getSharedPreferences("friday-controls", MODE_PRIVATE)
            fun render() { text = if (preferences.getBoolean("expanded-wake-direct", false)) "Direct verified device controls on" else "Direct verified device controls off" }
            render()
            setOnClickListener {
                if (canUseFriday()) {
                    preferences.edit().putBoolean("expanded-wake-direct", !preferences.getBoolean("expanded-wake-direct", false)).apply()
                    render()
                }
            }
        })
        layout.addView(Button(this).apply {
            val preferences = getSharedPreferences("friday-controls", MODE_PRIVATE)
            fun render() { text = if (preferences.getBoolean("personal-wake-direct", false)) "Personal wake: direct timers and brightness" else "Personal wake: confirm commands" }
            render()
            setOnClickListener {
                if (canUseFriday()) {
                    if (preferences.getBoolean("personal-wake-direct", false)) {
                        preferences.edit().putBoolean("personal-wake-direct", false).apply(); render()
                    } else {
                        val validated = PersonalWakeStore(this@MainActivity).load()?.use { true } == true
                        if (!validated) { status.text = "Complete and validate Teach Hey Friday first"; return@setOnClickListener }
                        android.app.AlertDialog.Builder(this@MainActivity).setTitle("Personal hands-free commands?")
                            .setMessage("Allow a validated personal wake followed by a complete timer or brightness command to run without a tap. False wake detections remain possible; this is not voice authentication. Other actions remain restricted. The direct timers and brightness switch also applies.")
                            .setNegativeButton("Keep confirmation", null)
                            .setPositiveButton("Enable") { _, _ -> if (canUseFriday()) { preferences.edit().putBoolean("personal-wake-direct", true).apply(); render() } }.show()
                    }
                }
            }
        })
        layout.addView(Button(this).apply {
            fun render() { text = if (feedback.soundEnabled) "Sound cues on" else "Sound cues off" }
            render()
            setOnClickListener { if (canUseFriday()) { feedback.toggleSound(); render() } }
        })
        layout.addView(Button(this).apply {
            fun render() { text = if (feedback.hapticsEnabled) "Haptic cues on" else "Haptic cues off" }
            render()
            setOnClickListener { if (canUseFriday()) { feedback.toggleHaptics(); render() } }
        })
        layout.addView(Button(this).apply {
            text = "Friday timers"
            setOnClickListener { if (canUseFriday()) timers.show() }
        })
        practiceButton = Button(this).apply {
            text = "Practice a command"
            setOnClickListener {
                if (!canUseFriday() || !power.enabled || thermallyLimited || workerActive) return@setOnClickListener
                if (!permitted()) {
                    requestFor(112, Manifest.permission.RECORD_AUDIO)
                    return@setOnClickListener
                }
                try {
                    val drill = practiceVault.read().recommended()
                    val dialog = android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Practice only")
                        .setMessage("Say “${drill.prompt}”. Friday stores an encrypted match count. Practice cannot request an action.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Start") { _, _ -> start(practice = drill) }
                        .create()
                    noticeDialog = dialog
                    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    dialog.show()
                } catch (_: Exception) {
                    status.text = "Practice history unavailable"
                }
            }
        }
        layout.addView(practiceButton)
        layout.addView(Button(this).apply {
            text = "Reset practice history"
            setOnClickListener {
                if (!canUseFriday() || workerActive) return@setOnClickListener
                val dialog = android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Delete practice history?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        if (canUseFriday() && !workerActive) {
                            status.text = try {
                                practiceVault.reset()
                                "Practice history deleted"
                            } catch (_: Exception) {
                                "Could not delete practice history"
                            }
                        }
                    }.create()
                noticeDialog = dialog
                dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                dialog.show()
            }
        })
        layout.addView(Button(this).apply {
            text = "Friday reminders"
            setOnClickListener { if (canUseFriday()) reminders.show() }
        })
        layout.addView(Button(this).apply {
            text = "Timer and reminder alerts"
            setOnClickListener {
                if (!canUseFriday()) return@setOnClickListener
                showAlertPermissions()
            }
        })
        layout.addView(Button(this).apply {
            val prefs = getSharedPreferences("friday-feedback", MODE_PRIVATE)
            fun render() { text = if (prefs.getBoolean("voice-cancel", false)) "Voice cancellation on" else "Voice cancellation off" }
            render()
            setOnClickListener {
                if (canUseFriday()) {
                    prefs.edit().putBoolean("voice-cancel", !prefs.getBoolean("voice-cancel", false)).apply()
                    render()
                }
            }
        })
        layout.addView(Button(this).apply {
            text = "Connected controls"
            setOnClickListener {
                if (!canUseFriday()) return@setOnClickListener
                val snapshot = permissions.snapshot()
                val options = listOf(FridayCapability.MEDIA, FridayCapability.WRITE_SETTINGS)
                val dialog = android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Optional Android permissions")
                    .setItems(options.map { "${it.title} · ${snapshot.states[it]?.label}" }.toTypedArray()) { _, index ->
                        openCapability(options[index])
                    }.setNegativeButton("Cancel", null).create()
                noticeDialog = dialog
                dialog.show()
            }
        })
        layout.addView(Button(this).apply {
            text = "Set default assistant"
            setOnClickListener {
                if (!canUseFriday()) return@setOnClickListener
                requestAssistantRole()
            }
        })
        confirmationButton = Button(this).apply {
            visibility = View.GONE
            setOnClickListener {
                val command = confirmation.consume(SystemClock.elapsedRealtime(), canUseFriday() && power.enabled && !thermallyLimited, gate::current)
                hideConfirmation()
                if (command != null) {
                    if (command is NativeCommand.ReminderDraft) {
                        reminders.review(command)
                    } else if (command is NativeCommand.Device) {
                        val outcome = hardware.request(command)
                        status.text = outcome
                        showCard(CardPhase.RESULT, outcome, dismiss = true)
                    } else if (command is NativeCommand.Timer || command is NativeCommand.TimerEdit) {
                        val outcome = if (command is NativeCommand.Timer) timers.create(command.seconds)
                            else timers.apply(command as NativeCommand.TimerEdit)
                        status.text = outcome
                        showCard(CardPhase.RESULT, outcome, dismiss = true)
                    } else if (command is NativeCommand.Communication) {
                        communications.pick(command.channel)
                    } else {
                        val outcome = controls.request(command)
                        status.text = outcome
                        showCard(if (outcome == "Handoff requested") CardPhase.REQUESTED else CardPhase.ERROR,
                            if (outcome == "Handoff requested") command.label else outcome, dismiss = true)
                    }
                }
            }
        }
        interactionCard.addControl(confirmationButton)
        layout.addView(Button(this).apply {
            text = "Prepare call or message"
            setOnClickListener {
                if (!canUseFriday() || !power.enabled || thermallyLimited || workerActive) return@setOnClickListener
                hideConfirmation()
                val channels = CommunicationChannel.entries
                val chooser = android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Choose handoff")
                    .setItems(channels.map { it.label }.toTypedArray()) { _, index -> communications.pick(channels[index]) }
                    .setNegativeButton("Cancel", null)
                    .create()
                noticeDialog = chooser
                chooser.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                chooser.show()
            }
        })
        layout.addView(Button(this).apply {
            text = "Copy full diagnostics & logs"
            setOnClickListener {
                if (!canUseFriday()) return@setOnClickListener
                val s = gate.snapshot()
                val snapshot = "Friday $buildVersion\nAndroid SDK: ${android.os.Build.VERSION.SDK_INT}\nModel provisioned: ${readyAsr() != null}; integrity ${asrVerified ?: "not checked in this activity"}\nMicrophone permission: ${permitted()}\n" + "Engine: sherpa-onnx 2.0.3 / Zipformer2 English (mixed precision)\n" +
                    "State: ${s.state}; reason: ${s.reason}; generation: ${s.generation}\n" +
                    "Accepted previews: ${s.accepted}; rejected: ${s.rejected}\n" +
                    "Wake model provisioned: ${readyWake() != null}\nAssistant role held: ${assistantRoleHeld()}\nActive assistant service: ${assistantSelected()}\n" +
                    "Notifications: ${checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED}\n" +
                    "Exact alarms: ${getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms() == true}\n" +
                    "Write settings: ${android.provider.Settings.System.canWrite(this@MainActivity)}\nMedia access: ${mediaAccessGranted()}\n" +
                    "Wake threshold: ${WakeCalibrationStore(this@MainActivity).threshold()}\n" +
                    "Friday enabled: ${power.enabled}; setup step: $setupStep\n" +
                    WakeRuntimeReport(this@MainActivity).readSummary() + "\n" + HandsFreeTrial.summary(this@MainActivity) + "\n" + acousticCalibration.diagnostics() + "\n" + report
                FridayTrace.export(this@MainActivity) { history ->
                    runOnUiThread {
                        if (!canUseFriday() || isDestroyed) return@runOnUiThread
                        val clip = ClipData.newPlainText("Friday diagnostics", snapshot + "\n\n" + history)
                        clip.description.extras = android.os.PersistableBundle().apply {
                            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                        Toast.makeText(this@MainActivity, "Full privacy-safe diagnostics copied", Toast.LENGTH_SHORT).show()
                    }
                }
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
        about.addView(identityMark(128))
        about.addView(TextView(this).apply {
            text = "Friday"
            textSize = 28f
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setAccessibilityHeading(true)
        })
        about.addView(TextView(this).apply {
            text = "Made by Mangaloads"
            textSize = 16f
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        })
        about.addView(TextView(this).apply {
            text = "Version $buildVersion\nOffline, with no telemetry.\n" +
                "Speech model: English streaming Zipformer2 English (mixed precision) (sherpa-onnx 2.0.3).\n" +
                "Wake model: GigaSpeech Zipformer 3.3M INT8 · Hey Friday."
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
            text = "Export encrypted practice"
            setOnClickListener { if (canUseFriday() && !workerActive) practiceTransfer.choose(export = true) }
        })
        about.addView(Button(this).apply {
            text = "Import encrypted practice"
            setOnClickListener { if (canUseFriday() && !workerActive) practiceTransfer.choose(export = false) }
        })
        about.addView(Button(this).apply {
            text = "Device checks"
            setOnClickListener {
                if (canUseFriday()) {
                    val body = assets.open("device-checks.txt").bufferedReader().use { it.readText() }
                    val dialog = android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Oppo Reno 10 5G checks")
                        .setMessage(body)
                        .setPositiveButton("Close", null).create()
                    noticeDialog = dialog
                    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    dialog.show()
                }
            }
        })
        about.addView(Button(this).apply {
            text = "Back to Friday"
            setOnClickListener { if (canUseFriday()) renderAccess() }
        })
        organizeHome(layout, identityMark(64))
        pages.addView(content)
        pages.addView(about)
        val scroll = ScrollView(this).apply {
            addView(pages)
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                cameraActivation.requestLayout()
                insets
            }
        }
        setContentView(scroll)
        scroll.requestApplyInsets()
        registerReceiver(screenOffReceiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        power.listen(powerListener)
        getSystemService(PowerManager::class.java)?.addThermalStatusListener(mainExecutor, thermalListener)
        renderAccess()
        provisionBundledModels()
    }

    private var noticeDialog: android.app.AlertDialog? = null

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun rounded(fill: Int, radius: Int = 16, stroke: Int? = null) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(fill); cornerRadius = dp(radius).toFloat()
            stroke?.let { setStroke(dp(1), it) }
        }

    private fun styleAction(view: Button, primary: Boolean = false) {
        view.isAllCaps = false
        view.textSize = 15f
        view.minHeight = dp(48)
        view.setPadding(dp(16), dp(8), dp(16), dp(8))
        val normal = rounded(if (primary) 0xff203957.toInt() else 0xffedf1f5.toInt(), 14)
        val disabled = rounded(0xffe4e7eb.toInt(), 14)
        view.background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), disabled)
            addState(intArrayOf(), android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x223b6b9f), normal, null))
        }
        view.setTextColor(android.content.res.ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(0xff69717c.toInt(), if (primary) 0xffffffff.toInt() else 0xff233347.toInt())))
        view.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun organizeHome(layout: LinearLayout, mark: ImageView) {
        val existing = (0 until layout.childCount).map { layout.getChildAt(it) }
        layout.removeAllViews()
        layout.setBackgroundColor(0xfff7f9fc.toInt())
        layout.addView(cameraActivation, LinearLayout.LayoutParams(-1, -2))
        layout.addView(interactionCard, LinearLayout.LayoutParams(-1, -2))
        layout.addView(status.apply {
            textSize = 15f
            setTextColor(0xff34465b.toInt())
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0xffe7eef5.toInt(), 14)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        setupPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(12))
            background = rounded(0xffffffff.toInt(), 22, 0xffdce4ed.toInt())
        }
        setupPanel.addView(mark)
        setupProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 9 }
        setupPanel.addView(setupProgress, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(14) })
        setupTitle = TextView(this).apply { textSize = 25f; setTextColor(0xff17283b.toInt()); setAccessibilityHeading(true) }
        setupPanel.addView(setupTitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        setupDetail = TextView(this).apply { textSize = 16f; setTextColor(0xff415269.toInt()); setPadding(0, dp(12), 0, dp(18)) }
        setupPanel.addView(setupDetail)
        setupPrimary = Button(this); styleAction(setupPrimary, true); setupPanel.addView(setupPrimary)
        setupSkip = Button(this); styleAction(setupSkip); setupPanel.addView(setupSkip)
        if (javaClass == MainActivity::class.java) layout.addView(Button(this).apply {
            text = "Run Friday system check"
            styleAction(this, true)
            setOnClickListener { checkPanel.show() }
        })
        layout.addView(setupPanel)
        homePanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val hero = TextView(this).apply {
            text = "Friday"
            textSize = 30f
            setTextColor(0xff182b41.toInt())
            setAccessibilityHeading(true)
        }
        homePanel.addView(hero)
        homePanel.addView(TextView(this).apply {
            text = "Your private, offline assistant"
            textSize = 16f; setTextColor(0xff526379.toInt()); setPadding(0, 0, 0, dp(18))
        })
        styleAction(button, true); homePanel.addView(button)
        styleAction(powerButton); homePanel.addView(powerButton)
        val groups = linkedMapOf<String, MutableList<Button>>(
            "Everyday actions" to mutableListOf(), "Voice & feedback" to mutableListOf(),
            "Permissions & connected controls" to mutableListOf(), "Advanced & diagnostics" to mutableListOf())
        val diagnosticsButton = existing.filterIsInstance<Button>().firstOrNull { it.text.toString() == "Copy full diagnostics & logs" }
        existing.filterIsInstance<Button>().filter { it !== button && it !== powerButton && it !== diagnosticsButton }.forEach { item ->
            val label = item.text.toString().lowercase()
            val category = when {
                item === modelButton || label.contains("reinstall") || label.contains("reset") ||
                    label.contains("stop wake") || label.contains("diagnostic") || label.contains("calibrate") -> "Advanced & diagnostics"
                item === wakeButton || item === enrollmentButton || item === practiceButton || label.contains("sound cues") || label.contains("haptic") ||
                    label.contains("voice cancellation") || label.contains("background wake") || label.contains("hands-free") -> "Voice & feedback"
                label.contains("connected controls") || label.contains("default assistant") ||
                    label.contains("alerts") -> "Permissions & connected controls"
                label.contains("about") -> "Advanced & diagnostics"
                else -> "Everyday actions"
            }
            groups.getValue(category).add(item)
        }
        groups.forEach { (title, items) ->
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val header = Button(this).apply {
                text = "$title  +"
                setOnClickListener {
                    val open = panel.visibility != View.VISIBLE
                    panel.visibility = if (open) View.VISIBLE else View.GONE
                    text = if (open) "$title  −" else "$title  +"
                }
            }
            styleAction(header)
            homePanel.addView(header)
            if (title == "Permissions & connected controls") {
                permissionStatus = TextView(this).apply {
                    textSize = 14f
                    setPadding(dp(12), dp(8), dp(12), dp(12))
                    setTextColor(0xff415269.toInt())
                }
                panel.addView(permissionStatus)
                FridayCapability.entries.forEach { capability ->
                    val action = Button(this).apply {
                        text = capability.title + if (capability.option…6224 tokens truncated…y && !importing
        renderSetup()
    }

    /** Verification is off the UI thread, cancellable on screen-off, and precedes a ready claim.
     * A thin APK never downloads missing weights: it exposes the compatible recovery picker. */
    private fun provisionBundledModels() {
        if (!canUseFriday() || !power.enabled || importing || workerActive || checkPanel.busy || acousticCalibration.active()) return
        if (asrVerified != null && wakeVerified != null &&
            (!bootstrapAvailable || asrVerified == true && wakeVerified == true)) return
        FridayTrace.event(this, TraceSource.SETUP, TraceEvent.MODEL_INSTALL, 0L, 0L)
        importing = true
        modelWorkCancelled = false
        bootstrapStatus = "Checking offline models…"
        status.text = bootstrapStatus
        renderModel()
        Thread({
            var asrOk: Boolean? = null
            var wakeOk: Boolean? = null
            val keepGoing = modelWorkGuard()
            val message = try {
                asrOk = vault.installed()?.let { vault.verifyWhile(it, keepGoing) } ?: false
                check(keepGoing())
                wakeOk = wakeVault.installed()?.let { wakeVault.verifyWhile(it, keepGoing) } ?: false
                check(keepGoing())
                if (bootstrapAvailable && (asrOk != true || wakeOk != true)) {
                    // Model replacement must never race a live JNI reader. Suspend wake on main,
                    // then acquire the existing cross-process kernel lease on this worker.
                    runOnUiThread { WakeLifecycle.suspend(this) }
                    val lease = modelImportLease(keepGoing) ?: error("Microphone resources still in use")
                    lease.use {
                        if (asrOk != true) {
                            assets.open("bootstrap/asr.zip").use { vault.installWhile(it, keepGoing, ::smokeAsr) }
                            asrOk = true
                        }
                        if (wakeOk != true) {
                            assets.open("bootstrap/kws.zip").use { wakeVault.installWhile(it, keepGoing, ::smokeWake) }
                            wakeOk = true
                        }
                    }
                }
                if (asrOk == true && wakeOk == true) "Offline models verified"
                else "Missing or corrupted model. Choose the matching recovery ZIP."
            } catch (e: Exception) {
                FridayTrace.exception(this, TraceSource.SETUP, e, 2L)
                if (!keepGoing()) "Model check paused" else "Model check or repair failed. Check storage and recovery pack."
            } catch (e: LinkageError) {
                FridayTrace.exception(this, TraceSource.SETUP, e, 2L)
                "Native model runtime unavailable"
            }
            val complete = keepGoing()
            FridayTrace.event(this, TraceSource.SETUP, TraceEvent.MODEL_INSTALL, 1L, (complete && asrOk == true && wakeOk == true).bit())
            runOnUiThread {
                importing = false
                if (complete) { asrVerified = asrOk; wakeVerified = wakeOk }
                bootstrapStatus = message
                if (!isDestroyed && canUseFriday()) {
                    status.text = message
                    renderModel()
                    if (complete && javaClass == MainActivity::class.java && asrOk == true && wakeOk == true) WakeLifecycle.resume(this)
                }
            }
        }, "friday-offline-bootstrap").start()
    }

    private fun modelWorkGuard(): () -> Boolean {
        var lastCheck = 0L
        var awake = true
        return {
            val now = SystemClock.elapsedRealtime()
            if (now - lastCheck >= 100L || lastCheck == 0L) {
                awake = WakeLifecycle.awake(this) && power.enabled
                lastCheck = now
            }
            !modelWorkCancelled && awake
        }
    }

    private fun modelImportLease(keepGoing: () -> Boolean): MicrophoneLease? {
        val deadline = SystemClock.elapsedRealtime() + 3000L
        while (keepGoing()) {
            val lease = MicrophoneLease.acquire(this)
            if (lease != null) return lease
            if (SystemClock.elapsedRealtime() >= deadline) break
            Thread.sleep(50)
        }
        return null
    }

    private fun smokeAsr(model: File) {
        check(power.enabled)
        StreamingSpeech(model).use { engine ->
            val silence = FloatArray(320)
            repeat(25) { check(power.enabled && WakeLifecycle.awake(this)); engine.accept(silence) }
        }
    }

    private fun smokeWake(model: File) {
        check(power.enabled)
        StreamingKeyword(model).use { engine ->
            val silence = FloatArray(320)
            repeat(25) { check(power.enabled && WakeLifecycle.awake(this) && engine.accept(silence, it * 320L) == null) }
        }
    }

    private fun importModel(uri: Uri, wake: Boolean = false) {
        if (wake) pickedWakePack = null else pickedPack = null
        importing = true
        modelWorkCancelled = false
        WakeLifecycle.suspend(this)
        renderModel()
        Thread({
            val keepGoing = modelWorkGuard()
            val message = try {
                val input = contentResolver.openInputStream(uri) ?: error("Model file unavailable")
                input.use {
                    val destination = if (wake) wakeVault else vault
                    val lease = modelImportLease(keepGoing) ?: error("Microphone resources still in use")
                    lease.use { destination.installWhile(input, keepGoing, if (wake) ::smokeWake else ::smokeAsr) }
                }
                "Model ready"
            } catch (_: Exception) {
                "Model pack rejected or unavailable"
            } catch (_: LinkageError) {
                "Native model runtime unavailable"
            }
            runOnUiThread {
                importing = false
                if (message == "Model ready") { if (wake) wakeVerified = true else asrVerified = true }
                if (!isDestroyed && canUseFriday()) {
                    status.text = message
                    renderModel()
                }
            }
        }, "friday-model-import").start()
    }

    private fun canUseFriday() = visible && WakeLifecycle.awake(this)

    private fun suspendCapture(message: String) {
        acousticCalibration.cancel()
        hardware.clearContext()
        communications.clear()
        hideConfirmation()
        enrollment = null
        gate.disable(StopReason.LIFECYCLE)
        if (canUseFriday()) status.text = message
    }

    private fun powerChanged() {
        if (!power.enabled) {
            wakeStatusPoll?.let(wakeStatusHandler::removeCallbacks)
            wakeStatusPoll = null
            suspendCapture(if (workerActive) "Off · releasing microphone and models" else "Off")
        }
        if (canUseFriday()) renderModel()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        suspendCapture("Listening stopped due to memory pressure")
    }

    override fun onDestroy() {
        wakeStatusPoll?.let(wakeStatusHandler::removeCallbacks)
        wakeStatusPoll = null
        checkPanel.close()
        FridayTrace.event(this, TraceSource.APP, TraceEvent.DESTROY)
        unregisterReceiver(screenOffReceiver)
        feedback.close()
        power.stopListening(powerListener)
        getSystemService(PowerManager::class.java)?.removeThermalStatusListener(thermalListener)
        modelWorkCancelled = true
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        FridayTrace.event(this, TraceSource.APP, TraceEvent.RESUME)
        FridayTrace.event(this, TraceSource.SETUP, TraceEvent.SETUP, setupStep.toLong(), assistantSelected().bit(), permitted().bit(), (readyAsr() != null && readyWake() != null).bit())
        visible = true
        checkPanel.refresh()
        feedback.prepare()
        if (javaClass == MainActivity::class.java) provisionBundledModels()
        timers.resume()
        reminders.resume()
        powerChanged()
        renderAccess()
        if (canUseFriday()) {
            communications.resumePendingSelection()
            practiceTransfer.resumePendingTransfer()
            if (javaClass == MainActivity::class.java && !workerActive && !importing && !acousticCalibration.active()) WakeLifecycle.resume(this)
        }
    }

    /** A notification can open only this private review task; never trusts an app-supplied command. */
    protected fun reviewBackgroundCommand(nonce: String?) {
        if (!canUseFriday() || !WakeBackgroundExecutor.allowed(this)) return
        val review = WakeCommandReview.take(this, nonce) ?: return
        val command = review.command.native() ?: return
        if (!review.command.needsActivity()) return
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Friday · Review command")
            .setMessage(review.command.reviewLabel())
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                if (canUseFriday() && WakeBackgroundExecutor.allowed(this) &&
                    HandsFreeTrial.sessionCurrent(this, review.session) &&
                    WakeDispatchPolicy.reviewFresh(review.issued, SystemClock.elapsedRealtime())) {
                    when (command) {
                        is NativeCommand.ReminderDraft -> reminders.review(command)
                        is NativeCommand.Communication -> communications.pick(command.channel)
                        else -> {
                            val outcome = controls.request(command)
                            status.text = outcome
                            showCard(if (outcome == "Handoff requested") CardPhase.REQUESTED else CardPhase.ERROR, outcome, true)
                        }
                    }
                }
            }.create()
        noticeDialog = dialog
        dialog.show()
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun showCard(phase: CardPhase, detail: String, dismiss: Boolean = false) {
        if (!canUseFriday()) return
        interactionCard.removeCallbacks(dismissCard)
        interactionCard.render(phase, detail)
        cameraActivation.removeCallbacks(clearLens)
        cameraActivation.present(phase)
        if (dismiss) interactionCard.postDelayed(dismissCard, 3500)
    }

    private fun hideConfirmation() {
        interactionCard.removeCallbacks(dismissCard)
        interactionCard.clear()
        cameraActivation.removeCallbacks(clearLens)
        cameraActivation.clearEffect()
        confirmation.cancel()
        confirmationButton.visibility = View.GONE
    }

    override fun onPause() {
        checkPanel.interrupt()
        FridayTrace.event(this, TraceSource.APP, TraceEvent.PAUSE)
        practiceTransfer.pause()
        acousticCalibration.cancel()
        modelWorkCancelled = true
        feedback.close()
        hardware.clearContext()
        timers.pause()
        reminders.pause()
        communications.pause()
        hideConfirmation()
        visible = false
        enrollment = null
        noticeDialog?.dismiss()
        noticeDialog = null
        gate.disable(StopReason.LIFECYCLE)
        status.text = "Ready when Friday is in the foreground"
        renderAccess()
        super.onPause()
    }
    private fun update(t: SessionToken, message: String, phase: CardPhase = CardPhase.LISTENING) = runOnUiThread {
        if (canUseFriday() && gate.current(t)) {
            status.text = message
            showCard(phase, message)
        }
    }
    private fun callMode(manager: AudioManager) = manager.mode == AudioManager.MODE_IN_CALL || manager.mode == AudioManager.MODE_IN_COMMUNICATION || manager.mode == AudioManager.MODE_RINGTONE
    /** Only the non-exported system-assistant Activity can request this path.
     * No caller-supplied command or transcript is accepted. */
    protected fun activateFromSystemAssistant() {
        if (!canUseFriday() || !assistantSelected()) {
            FridayTrace.event(this, TraceSource.NATIVE, TraceEvent.STOP_REASON, 20L); return
        }
        if (!power.enabled) { FridayTrace.event(this, TraceSource.NATIVE, TraceEvent.STOP_REASON, 21L); status.text = "Friday is off. Enable it manually."; return }
        if (thermallyLimited) { FridayTrace.event(this, TraceSource.NATIVE, TraceEvent.STOP_REASON, 22L); status.text = "Friday paused while the device cools"; return }
        if (readyAsr() == null || importing || !permitted()) {
            FridayTrace.event(this, TraceSource.NATIVE, TraceEvent.STOP_REASON, 23L)
            status.text = "Complete Friday's setup to use the system assistant"
            renderSetup()
            return
        }
        // All foreground activations use the same microphone handoff.
        start(waitForLease = true)
    }

    @Suppress("DEPRECATION")
    private fun wakeServiceRunning(): Boolean = try {
        getSystemService(android.app.ActivityManager::class.java)?.getRunningServices(Int.MAX_VALUE)?.any {
            it.service.packageName == packageName && it.service.className == BackgroundWakeService::class.java.name && it.foreground
        } == true
    } catch (_: RuntimeException) { false }

    private fun start(wakeTest: Boolean = false, drill: WakeEnrollment? = null, practice: Drill? = null,
        waitForLease: Boolean = false) {
        val source = if (waitForLease) TraceSource.NATIVE else if (wakeTest) TraceSource.WAKE else if (practice != null) TraceSource.TRAINING else TraceSource.MANUAL
        FridayTrace.event(this, source, TraceEvent.START)
        if (!canUseFriday() || !power.enabled || thermallyLimited || workerActive || importing || acousticCalibration.active() || !permitted()) {
            FridayTrace.event(this, source, TraceEvent.START_BLOCKED, canUseFriday().bit(), power.enabled.bit(), thermallyLimited.bit(), workerActive.bit(), permitted().bit()); return
        }
        communications.clear()
        hideConfirmation()
        val model = readyAsr() ?: run { FridayTrace.event(this, source, TraceEvent.MODEL_CHECK, 0L); return }
        val wakeModel = if (wakeTest) readyWake() ?: run { FridayTrace.event(this, source, TraceEvent.MODEL_CHECK, 0L); return } else null
        val manager = getSystemService(AudioManager::class.java) ?: run { status.text = "Audio manager unavailable"; return }
        gate.enable(true)
        val t = gate.activate() ?: return
        // Revoke the previous action session and stop wake capture before every foreground entry.
        // The file lease is the release acknowledgement, not an arbitrary sleep.
        val resumePermit = HandsFreeTrial.pauseForManual(this, !wakeTest && drill == null && practice == null && wakeServiceRunning())
        FridayTrace.event(this, source, TraceEvent.STOP_REQUEST)
        stopService(Intent(this, BackgroundWakeService::class.java))
        // Acquire on the worker, not the UI thread.
        var microphoneLease: MicrophoneLease? = null
        token = t; workerActive = true; button.text = "Cancel"; status.text = "Loading model…"
        renderModel()
        showCard(CardPhase.ACTIVATING, "")
        feedback.cue(cameraActivation, FridayCue.MANUAL, allowSound = !wakeTest)
        Thread({
            var mic: AudioRecord? = null
            var speech: StreamingAsr? = null
            val endpointer = SemanticEndpointer()
            var keyword: KeywordDetector? = null
            val wakeHistory = if (wakeTest) PcmRing(WakeCaptureWindow.SAMPLES) else null
            val replay = if (wakeTest) FloatArray(WakeCaptureWindow.SAMPLES) else null
            var detected = false
            var peak = 0
            var clipped = 0
            var drillResult: Boolean? = null
            val pcm = ShortArray(320)
            val samples = FloatArray(320)
            var callback: AudioManager.AudioRecordingCallback? = null
            var modeListener: AudioManager.OnModeChangedListener? = null
            var initMs = 0L
            var endpointNs = 0L
            var decodeNs = 0L
            var captured = 0L
            var nonQuiet = 0L
            var highestPeak = 0f
            val signal = CaptureSignal()
            val reads = PcmReadPolicy(pcm.size)
            var stage = 1L
            var outcome = "Cancelled"
            var preview: RecognitionPreview? = null
            val cpuStart = SystemClock.currentThreadTimeMillis()
            var pss = 0L
            try {
                val leaseDeadline = SystemClock.elapsedRealtime() + 3000L
                do {
                    if (!gate.current(t) || !power.enabled || !permitted() || callMode(manager)) {
                        gate.suspend(StopReason.MIC_BUSY)
                        outcome = "Microphone unavailable"
                        return@Thread
                    }
                    microphoneLease = MicrophoneLease.acquire(this)
                    if (microphoneLease != null || SystemClock.elapsedRealtime() >= leaseDeadline) break
                    Thread.sleep(50)
                } while (true)
                FridayTrace.event(this, source, TraceEvent.LEASE, (microphoneLease != null).bit())
                if (microphoneLease == null) {
                    gate.fail(t, StopReason.MIC_BUSY)
                    outcome = "Previous capture is still releasing — retry"
                    return@Thread
                }
                if (callMode(manager)) { gate.suspend(StopReason.MIC_BUSY); outcome = "Microphone busy"; return@Thread }
                stage = 2L
                val asrGood = vault.verifyWhile(model) { gate.current(t) && power.enabled }
                val wakeGood = wakeModel == null || wakeVault.verifyWhile(wakeModel) { gate.current(t) && power.enabled }
                val verified = asrGood && wakeGood
                if (gate.current(t) && !verified) runOnUiThread {
                    if (!asrGood) asrVerified = false
                    if (!wakeGood) wakeVerified = false
                }
                FridayTrace.event(this, source, TraceEvent.MODEL_CHECK, verified.bit())
                if (!verified) {
                    gate.fail(t, StopReason.ENGINE_FAILURE)
                    outcome = "Model integrity check failed. Reinstall the model packs."
                    return@Thread
                }
                if (!gate.current(t) || !power.enabled) return@Thread
                stage = 3L
                val init = SystemClock.elapsedRealtime()
                val engine = StreamingSpeech(model)
                speech = engine
                keyword = wakeModel?.let { StreamingKeyword(it, WakeCalibrationStore(this).threshold()) }
                val controlPassed = if (wakeTest) AcousticControl.check(this, source, engine, listOfNotNull(keyword as? StreamingKeyword))
                    else AcousticControl.checkManual(this, source, engine)
                // Synthetic control is diagnostic, never a substitute for live evidence.
                if (!controlPassed) FridayTrace.event(this, source, TraceEvent.STOP_REASON, 24L)
                initMs = SystemClock.elapsedRealtime() - init
                FridayTrace.event(this, source, TraceEvent.MODEL_INIT, initMs)
                stage = 4L
                if (!gate.current(t) || !permitted()) return@Thread
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                require(min > 0)
                val rec = AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
                mic = rec
                check(rec.state == AudioRecord.STATE_INITIALIZED)
                val recordingCallback = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                        if (gate.current(t) && configs.any { it.isClientSilenced }) { FridayTrace.event(this@MainActivity, source, TraceEvent.MIC_SILENCED); gate.suspend(StopReason.MIC_BUSY) }
                    }
                }
                callback = recordingCallback
                rec.registerAudioRecordingCallback(mainExecutor, recordingCallback)
                val listener = AudioManager.OnModeChangedListener { mode ->
                    FridayTrace.event(this, source, TraceEvent.AUDIO_MODE, mode.toLong())
                    if (gate.current(t) && (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE)) gate.suspend(StopReason.MIC_BUSY)
                }
                modeListener = listener
                manager.addOnModeChangedListener(mainExecutor, listener)
                if (!gate.current(t) || !permitted() || callMode(manager)) {
                    gate.suspend(StopReason.MIC_BUSY); return@Thread
                }
                rec.startRecording()
                check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                FridayTrace.event(this, source, TraceEvent.MIC_READY, maxOf(min, 6400).toLong(), MediaRecorder.AudioSource.MIC.toLong(), (rec.activeRecordingConfiguration?.isClientSilenced == true).bit())
                if (!gate.capturing(t)) return@Thread
                stage = 5L
                update(t, practice?.let { "Ready — say ${it.prompt}" } ?: drill?.instruction ?: if (wakeTest) "Ready — say ${WakeConfig.PHRASE} and a command" else "Ready — speak now")
                var deadline = SystemClock.elapsedRealtime() + if (wakeTest) 8_000 else 12_000
                while (gate.current(t) && SystemClock.elapsedRealtime() < deadline) {
                    if (!permitted()) { gate.suspend(StopReason.PERMISSION); break }
                    val n = rec.read(pcm, reads.filled, pcm.size - reads.filled, AudioRecord.READ_NON_BLOCKING)
                    if (n < 0) FridayTrace.event(this, source, TraceEvent.AUDIO_READ_ERROR, n.toLong())
                    when (reads.accept(n)) {
                        PcmReadPolicy.Result.FRAME -> Unit
                        PcmReadPolicy.Result.MORE -> continue
                        PcmReadPolicy.Result.WAIT -> { Thread.sleep(8); continue }
                        PcmReadPolicy.Result.DEAD -> { gate.fail(t, StopReason.MIC_BUSY); outcome = "Microphone disconnected — retry"; break }
                        PcmReadPolicy.Result.STALLED -> { gate.fail(t, StopReason.MIC_BUSY); outcome = "No microphone audio — retry"; break }
                        PcmReadPolicy.Result.ERROR -> error("capture failed")
                    }
                    if (!gate.current(t)) break
                    var frameLevel = 0f
                    for (i in pcm.indices) {
                        samples[i] = pcm[i] / 32768f
                        frameLevel = maxOf(frameLevel, kotlin.math.abs(samples[i]))
                        if (drill != null) {
                            val amplitude = kotlin.math.abs(pcm[i].toInt())
                            peak = maxOf(peak, amplitude)
                            if (amplitude >= 32760) clipped++
                        }
                    }
                    signal.observe(pcm)
                    val firstSample = captured
                    captured += pcm.size
                    highestPeak = maxOf(highestPeak, frameLevel)
                    if (frameLevel >= 0.012f) nonQuiet++
                    if (captured % 16000L == 0L) {
                        FridayTrace.event(this, source, TraceEvent.SIGNAL, *signal.values())
                        FridayTrace.event(this, source, TraceEvent.AUDIO_SUMMARY, captured, nonQuiet, (highestPeak * 1000).toLong(), reads.partialReads, reads.emptyReads)
                        FridayTrace.event(this, source, TraceEvent.ASR_SUMMARY, *engine.traceValues())
                        (keyword as? StreamingKeyword)?.let { FridayTrace.event(this, source, TraceEvent.KWS_SUMMARY, *it.traceValues()) }
                    }
                    if (captured % 1600L == 0L) runOnUiThread {
                        if (canUseFriday() && gate.current(t)) cameraActivation.amplitude(frameLevel)
                    }
                    val start = SystemClock.elapsedRealtimeNanos()
                    val detector = keyword
                    if (detector != null && wakeHistory != null && replay != null) {
                        wakeHistory.append(samples)
                        val wake = detector.accept(samples, firstSample)
                        if (wake == null) {
                            decodeNs += SystemClock.elapsedRealtimeNanos() - start
                            pcm.fill(0); samples.fill(0f)
                            continue
                        }
                        FridayTrace.event(this, source, TraceEvent.WAKE_HIT, (wakeHistory.endSample - wakeHistory.firstSample))
                        val onset = WakeCaptureWindow.retainedStart(wake, wakeHistory)
                            ?: error("Wake handoff fell outside retained audio")
                        val count = wakeHistory.copyFrom(onset, replay)
                            ?: error("Wake handoff fell outside retained audio")
                        if (count > 0) {
                            val seed = replay.copyOf(count)
                            try { engine.accept(seed) } finally { seed.fill(0f) }
                        }
                        replay.fill(0f)
                        wakeHistory.clear()
                        keyword = null
                        detector.close()
                        detected = true
                        if (drill != null) {
                            drillResult = true
                            gate.cancel(t)
                            break
                        }
                        deadline = SystemClock.elapsedRealtime() + 12_000
                        update(t, "Wake phrase detected — listening")
                        runOnUiThread { if (canUseFriday() && gate.current(t)) feedback.cue(cameraActivation, FridayCue.WAKE) }
                    } else {
                        engine.accept(samples)
                    }
                    endpointer.frame(samples)
                    val nativeEndpoint = engine.endpoint()
                    if (captured % 1600L == 0L) {
                        val partial = engine.text()
                        endpointer.prepare(if (wakeTest && detected) WakeTail.command(partial) else partial, 100)
                    }
                    val ended = endpointer.mayFinish(nativeEndpoint)
                    if (captured % 16000L == 0L || ended) FridayTrace.event(this, source, TraceEvent.ENDPOINT, *endpointer.traceValues(nativeEndpoint))
                    decodeNs += SystemClock.elapsedRealtimeNanos() - start
                    pcm.fill(0); samples.fill(0f)
                    if (ended && SystemClock.elapsedRealtime() < deadline && gate.finalizing(t)) {
                        endpointNs = SystemClock.elapsedRealtimeNanos()
                        update(t, "", CardPhase.PROCESSING)
                        // Release the microphone before final text extraction and native teardown.
                        rec.stop()
                        callback?.let { rec.unregisterAudioRecordingCallback(it) }; callback = null
                        rec.release(); mic = null
                        if (gate.current(t)) {
                            val finished = engine.text()
                            val finalText = if (wakeTest && detected) WakeTail.command(finished) else finished
                            val stable = endpointer.stableFinal(finalText, nativeEndpoint)
                            preview = gate.finish(t, finalText, stable)
                            FridayTrace.event(this, source, TraceEvent.FINAL, finalText.isNotBlank().bit(), (preview?.instruction != null).bit(), (stable != null).bit(), (wakeTest && detected).bit())
                            outcome = if (preview == null) "No supported preview" else "Supported recognition preview"
                        }
                        break
                    }
                }
                if (gate.snapshot().state == AudioState.CAPTURING && gate.current(t)) {
                    FridayTrace.event(this, source, TraceEvent.ENDPOINT, *endpointer.traceValues(engine.endpoint()))
                    gate.cancel(t, StopReason.TIMEOUT)
                    if (drill != null) drillResult = false
                    outcome = if (wakeTest && !detected) "Wake phrase not detected" else "Timed out — no result"
                }
                pss = Debug.getPss()
            } catch (e: Exception) {
                FridayTrace.exception(this, source, e, stage)
                gate.fail(t, StopReason.ENGINE_FAILURE); outcome = "Recognition unavailable"
            } catch (e: LinkageError) {
                FridayTrace.exception(this, source, e, stage)
                gate.fail(t, StopReason.ENGINE_FAILURE); outcome = "Native engine unavailable"
            } finally {
                try { mic?.let { rec ->
                    try { if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) rec.stop() } catch (_: Exception) {}
                    try { callback?.let { rec.unregisterAudioRecordingCallback(it) } } catch (_: Exception) {}
                    try { rec.release() } catch (_: Exception) {}
                } } finally {
                    try { modeListener?.let { manager.removeOnModeChangedListener(it) } } catch (_: Exception) {}
                    pcm.fill(0); samples.fill(0f); replay?.fill(0f); wakeHistory?.clear()
                    FridayTrace.event(this, source, TraceEvent.AUDIO_SUMMARY, captured, nonQuiet, (highestPeak * 1000).toLong(), reads.partialReads, reads.emptyReads)
                    (speech as? StreamingSpeech)?.let { FridayTrace.event(this, source, TraceEvent.ASR_SUMMARY, *it.traceValues()) }
                    (keyword as? StreamingKeyword)?.let { FridayTrace.event(this, source, TraceEvent.KWS_SUMMARY, *it.traceValues()) }
                    try { keyword?.close() } catch (_: Exception) { gate.fail(t, StopReason.ENGINE_FAILURE) }
                    catch (_: LinkageError) { gate.fail(t, StopReason.ENGINE_FAILURE) }
                    try { speech?.close() } catch (_: Exception) { gate.fail(t, StopReason.ENGINE_FAILURE) }
                    catch (_: LinkageError) { gate.fail(t, StopReason.ENGINE_FAILURE) }
                    try { microphoneLease?.close() } catch (_: Exception) { }
                    val endpointToCleanup = if (endpointNs == 0L) 0L else (SystemClock.elapsedRealtimeNanos() - endpointNs) / 1_000_000
                    FridayTrace.event(this, source, TraceEvent.SIGNAL, *signal.values())
                    FridayTrace.event(this, source, TraceEvent.FINISH, (if (outcome.startsWith("Timed out") || outcome == "Wake phrase not detected") StopReason.TIMEOUT else gate.snapshot().reason).ordinal.toLong(), captured, initMs, decodeNs / 1_000_000, pss)
                    val metrics = "Outcome: " + outcome +
                        "\nEndpoint to worker cleanup ms: " + endpointToCleanup + "\nModel init ms: " + initMs +
                        "\nDecode work ms: " + decodeNs / 1_000_000 +
                        "\nCaptured samples: " + captured +
                        "\nWake trial detected: " + detected +
                        "\nWorker CPU ms: " + (SystemClock.currentThreadTimeMillis() - cpuStart) +
                        "\nSampled process PSS KiB: " + pss + " (not peak/total)\nCapture complete; action outcome separate"
                    runOnUiThread {
                        workerActive = false; token = null
                        if (!isDestroyed) {
                            button.text = "Start listening"; renderModel()
                            report = metrics
                            val s = gate.snapshot()
                            if (canUseFriday() && power.enabled) {
                                val cue = when {
                                    s.state == AudioState.ERROR || s.state == AudioState.SUSPENDED -> FridayCue.ERROR
                                    preview?.instruction is NativeCommand.Cancel || outcome == "Cancelled" -> FridayCue.CANCEL
                                    practice != null && preview?.instruction == practice.command -> FridayCue.SUCCESS
                                    else -> FridayCue.DISMISS
                                }
                                feedback.cue(cameraActivation, cue)
                            }
                            if (canUseFriday() && !power.enabled) status.text = "Off"
                            else if (canUseFriday() && practice != null && gate.current(t)) {
                                val match = preview?.instruction == practice.command
                                status.text = try {
                                    practiceVault.record(practice, match)
                                    val summary = if (match) "Practice matched" else "Practice did not match"
                                    showCard(if (match) CardPhase.SUCCESS else CardPhase.RESULT, if (match) "" else summary, dismiss = true)
                                    summary
                                } catch (_: Exception) {
                                    "Practice history could not be saved"
                                }
                            } else if (canUseFriday() && drill != null && drill === enrollment && drillResult != null &&
                                s.state != AudioState.ERROR && s.state != AudioState.SUSPENDED) {
                                val usable = peak >= 250 && clipped <= maxOf(1L, captured / 100)
                                val advanced = drill.record(drillResult == true, usable)
                                status.text = if (advanced) drill.instruction else "Retry with clearer audio. ${drill.instruction}"
                                showCard(CardPhase.RESULT, status.text.toString(), dismiss = true)
                                if (drill.complete) { enrollment = null; renderModel() }
                            } else if (canUseFriday()) status.text = when {
                                gate.current(t) -> {
                                    val result = preview
                                    val instruction = result?.instruction
                                    val direct = instruction?.let { WakeTrialCommand.from(it) }
                                    var userOutcome = outcome
                                    if (instruction is NativeCommand.Cancel) {
                                        communications.clear()
                                        hideConfirmation()
                                        showCard(CardPhase.CANCELLED, "", dismiss = true)
                                        userOutcome = "Cancelled"
                                    } else if (instruction is NativeCommand.Calculation) {
                                        showCard(CardPhase.RESULT, instruction.label, dismiss = true)
                                        userOutcome = "Calculation complete"
                                    } else if (practice == null && !wakeTest && result != null && direct != null &&
                                        getSharedPreferences("friday-controls", MODE_PRIVATE).getBoolean("direct-local-timers", true) &&
                                        endpointNs > 0L && SystemClock.elapsedRealtimeNanos() - endpointNs in 0L..3_000_000_000L &&
                                        canUseFriday() && power.enabled && permitted() && !thermallyLimited &&
                                        gate.consumeDirect(result)) {
                                        FridayTrace.event(this@MainActivity, source, TraceEvent.ACTION_AUTH, 1L)
                                        val executed = DirectLocalActions.execute(this@MainActivity, direct)
                                        executed.timerId?.let(timers::selectCreated)
                                        userOutcome = executed.detail
                                        report = metrics + "\nDirect action outcome: " + executed.outcome.name
                                        showCard(if (executed.outcome in setOf(HandsFreeTrial.Outcome.TIMER_STARTED, HandsFreeTrial.Outcome.SETTING_UPDATED))
                                            CardPhase.RESULT else CardPhase.ERROR, executed.detail, dismiss = true)
                                    } else if (practice == null && !wakeTest && instruction is NativeCommand.OpenSettings &&
                                        result?.evidence == RecognitionEvidence.STABLE_ACOUSTIC_FINAL) {
                                        // Manual push-to-talk and exact complete allowlisted settings grammar.
                                        if (canUseFriday() && power.enabled && gate.current(t)) {
                                            val handoff = controls.request(instruction)
                                            showCard(if (handoff == "Handoff requested") CardPhase.REQUESTED else CardPhase.ERROR, handoff, dismiss = true)
                                            userOutcome = handoff
                                        }
                                    } else if (practice == null && !wakeTest && result != null && instruction != null) {
                                        showCard(CardPhase.CONFIRMATION, "")
                                        confirmation.offer(result, SystemClock.elapsedRealtime())
                                        confirmationButton.text = instruction.label
                                        confirmationButton.visibility = View.VISIBLE
                                        confirmationButton.postDelayed({ if (gate.current(t)) hideConfirmation() }, 20_000)
                                        userOutcome = "Review the command before continuing"
                                    } else {
                                        showCard(CardPhase.RESULT, instruction?.label ?: outcome, dismiss = true)
                                    }
                                    userOutcome
                                }
                                s.state == AudioState.ERROR || s.state == AudioState.SUSPENDED -> {
                                    showCard(CardPhase.ERROR, outcome, dismiss = true)
                                    outcome
                                }
                                else -> {
                                    showCard(CardPhase.RESULT, outcome, dismiss = true)
                                    "Stopped — no action executed"
                                }
                            }
                            // Resume only the previously active trial, after capture cleanup and a fresh permit.
                            val resume = HandsFreeTrial.consumeManualResume(this@MainActivity, resumePermit)
                            if (resume && ManualWakeResumePolicy.eligible(true,
                                    !workerActive, canUseFriday(), power.enabled,
                                    permitted() && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                                    manager.mode == AudioManager.MODE_NORMAL, !thermallyLimited)) {
                                startBackgroundTrial(showStatus = false)
                            }
                        } else HandsFreeTrial.consumeManualResume(this@MainActivity, resumePermit)
                    }
                }
            }
        }, "friday-asr").start()
    }
}
