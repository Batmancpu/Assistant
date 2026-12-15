package com.mangoloads.siri

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.provider.Settings
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Explicitly started software wake trial. Background samples stay in bounded RAM. */
class BackgroundWakeService : Service() {
    private val stop = AtomicBoolean(false)
    private val discontinuity = AtomicBoolean(false)
    private val deadRecorder = AtomicBoolean(false)
    private val captureEnding = AtomicBoolean(true)
    private val yielded = AtomicBoolean(false)
    private val availability = ArrayBlockingQueue<Unit>(1)
    private val keyboardMic = KeyboardMicGate()
    private var keyboardReceiverRegistered = false
    private var screenReceiverRegistered = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF || !unlockedInteractive()) suspendForScreen()
        }
    }
    private val terminal = AtomicReference(WakeTrialState.STOPPED)
    private val activeRecorder = AtomicReference<AudioRecord?>()
    private val frames = ArrayBlockingQueue<Frame>(150)
    private var worker: Thread? = null
    @Volatile private var actionSession: String? = null
    @Volatile private var lastEvent = "Awaiting wake phrase"
    private val report by lazy { WakeRuntimeReport(this) }
    private val audio by lazy { requireNotNull(getSystemService(AudioManager::class.java)) }
    private val thermal by lazy { requireNotNull(getSystemService(PowerManager::class.java)) }
    private val thermalListener = PowerManager.OnThermalStatusChangedListener {
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.THERMAL, it.toLong())
        if (it >= PowerManager.THERMAL_STATUS_SEVERE) end("Paused for thermal pressure", WakeTrialState.LIMITED)
    }
    private val modeListener = AudioManager.OnModeChangedListener {
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.AUDIO_MODE, it.toLong())
        if (it != AudioManager.MODE_NORMAL) requestYield(16L)
        availability.offer(Unit)
    }
    // Only recording-count evidence is used. No external app identity or recording content.
    private val availabilityListener = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            if (configs.size > 1 && activeRecorder.get() != null && !captureEnding.get()) requestYield(16L)
            availability.offer(Unit)
        }
    }
    /** Runtime-only receiver: OFF/absent Friday is never cold-started by the keyboard.
     * Android shares the real sender UID/package, not a caller-supplied identity. */
    private val keyboardReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val uid = sentFromUid
            val pkg = sentFromPackage
            val token = intent.getStringExtra("token").orEmpty()
            val begin = intent.action == KeyboardMicGate.BEGIN
            if (!KeyboardMicGate.tokenValid(token) || !trustedKeyboard(uid, pkg, intent.action != KeyboardMicGate.END)) {
                if (begin && isOrderedBroadcast) resultCode = KeyboardMicGate.DENIED
                return
            }
            val now = SystemClock.elapsedRealtime()
            when (intent.action) {
                KeyboardMicGate.BEGIN -> {
                    if (!isOrderedBroadcast) return
                    if (stop.get() || !KeyboardMicGate.fresh(intent.getLongExtra("issued", -1L), now)) {
                        resultCode = KeyboardMicGate.DENIED; return
                    }
                    val grant = keyboardMic.begin(uid, token, now)
                    if (grant == null) { resultCode = KeyboardMicGate.BUSY; return }
                    requestYield(19L, deferStop = true)
                    if (grant.wakeRelease == null) {
                        FridayTrace.event(this@BackgroundWakeService, TraceSource.WAKE, TraceEvent.KEYBOARD_RELEASE, 1L, SystemClock.elapsedRealtime()-now)
                        resultCode = KeyboardMicGate.ACK
                        return
                    }
                    val reply = goAsync()
                    Thread({
                        try {
                            val released = grant.wakeRelease.await(1_500L, TimeUnit.MILLISECONDS)
                            val owned = keyboardMic.owns(uid, token, SystemClock.elapsedRealtime())
                            FridayTrace.event(this@BackgroundWakeService, TraceSource.WAKE, TraceEvent.KEYBOARD_RELEASE, (released && owned).bit(), SystemClock.elapsedRealtime()-now)
                            reply.resultCode = if (released && owned) KeyboardMicGate.ACK else KeyboardMicGate.BUSY
                            if (!released || !owned) keyboardMic.end(uid, token)
                        } catch (_: InterruptedException) {
                            keyboardMic.end(uid, token)
                            reply.resultCode = KeyboardMicGate.BUSY
                        } finally {
                            availability.offer(Unit)
                            reply.finish()
                        }
                    }, "friday-keyboard-mic-ack").start()
                }
                KeyboardMicGate.RENEW -> if (KeyboardMicGate.fresh(intent.getLongExtra("issued", -1L), now)) {
                    keyboardMic.renew(uid, token, now)
                }
                KeyboardMicGate.END -> if (keyboardMic.end(uid, token)) availability.offer(Unit)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun trustedKeyboard(uid: Int, pkg: String?, selectedRequired: Boolean): Boolean = try {
        if (uid < 0 || pkg != KeyboardMicGate.BOARD ||
            packageManager.getPackageUid(KeyboardMicGate.BOARD, 0) != uid) false
        else if (!selectedRequired) true
        else ComponentName.unflattenFromString(Settings.Secure.getString(contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty())?.packageName == KeyboardMicGate.BOARD
    } catch (_: Exception) { false }

    private data class Frame(val firstSample: Long, val data: FloatArray)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.SERVICE_START)
        if (intent?.action != START ||
            !unlockedInteractive() || !WakeRuntimePermit.valid(this, intent.getStringExtra("action-session")) ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, 1L)
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker != null) return START_REDELIVER_INTENT
        actionSession = intent.getStringExtra("action-session")
        val notifications = requireNotNull(getSystemService(NotificationManager::class.java))
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Friday wake trial", NotificationManager.IMPORTANCE_LOW))
        if (!notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, 2L)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification("Preparing microphone"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: RuntimeException) {
            FridayTrace.exception(this, TraceSource.WAKE, e, 1L)
            stopSelf()
            return START_NOT_STICKY
        }
        report.write(WakeTrialState.PREPARING)
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        screenReceiverRegistered = true
        if (!unlockedInteractive()) { suspendForScreen(); stopSelf(); return START_NOT_STICKY }
        audio.addOnModeChangedListener(mainExecutor, modeListener)
        audio.registerAudioRecordingCallback(availabilityListener, Handler(Looper.getMainLooper()))
        thermal.addThermalStatusListener(mainExecutor, thermalListener)
        try {
            registerReceiver(keyboardReceiver, IntentFilter().apply {
                addAction(KeyboardMicGate.BEGIN); addAction(KeyboardMicGate.RENEW); addAction(KeyboardMicGate.END)
            }, Manifest.permission.RECORD_AUDIO, null, Context.RECEIVER_EXPORTED)
            keyboardReceiverRegistered = true
        } catch (_: RuntimeException) { /* Generic Android contention recovery remains available. */ }
        worker = Thread(::runTrial, "friday-wake-decoder").also { it.start() }
        return START_REDELIVER_INTENT
    }

    private fun suspendForScreen() {
        if (!stop.compareAndSet(false, true)) return
        captureEnding.set(true)
        terminal.set(WakeTrialState.STOPPED)
        availability.offer(Unit)
        val session = actionSession
        if (session != null) sendBroadcast(Intent(this, WakeLifecycleReceiver::class.java)
            .setAction(WakeLifecycleReceiver.LOCK).putExtra("session", session))
        // Decoder owns release. Do not block the UI receiver on native recorder stop.
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, 25L)
    }

    private fun requestYield(reason: Long, deferStop: Boolean = false) {
        if (stop.get()) return
        if (yielded.compareAndSet(false, true)) {
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, reason)
            captureEnding.set(true)
            lastEvent = "Microphone yielded; waiting for availability"
            // For the explicit handshake, the decoder owns stop/release and acknowledges only after cleanup.
            // The decoder observes yielded and performs all native stop/release work.
        }
        availability.offer(Unit)
    }

    private fun recordingCount(): Int = try { audio.activeRecordingConfigurations.size }
        catch (_: RuntimeException) { Int.MAX_VALUE }

    /** Existing foreground service waits without an open recorder or native model.
     * Coalesced callbacks wake the worker; a slow bounded poll handles lost callbacks.
     * Never start a new foreground service from background. */
    private fun awaitMicrophone(notBefore: Long): Boolean {
        var reported = false
        while (!stop.get()) {
            if (!unlockedInteractive()) { suspendForScreen(); return false }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                end("Microphone permission revoked", WakeTrialState.BUSY); return false
            }
            if (thermal.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                end("Paused for thermal pressure", WakeTrialState.LIMITED); return false
            }
            val keyboardWait = keyboardMic.remaining(SystemClock.elapsedRealtime())
            val available = keyboardWait == 0L && MicrophoneRecoveryPolicy.available(audio.mode == AudioManager.MODE_NORMAL, recordingCount())
            val wait = notBefore - SystemClock.elapsedRealtime()
            if (available && wait <= 0) return !stop.get()
            if (!reported) {
                report.estimatedQueueMillis = 0
                report.write(WakeTrialState.BUSY)
                lastEvent = "Waiting for microphone; no recording"
                publish("Microphone paused — will resume")
                reported = true
            }
            availability.poll(if (keyboardWait > 0) keyboardWait.coerceIn(1L, 8_000L) else if (available) wait.coerceIn(1L, 15_000L) else 15_000L, TimeUnit.MILLISECONDS)
        }
        return false
    }

    private fun runTrial() {
        var stage = 1L
        var nextAttemptAt = 0L
        var retryDelay = 350L
        val models = WakeModelFiles(this)
        var recoveries = 0
        var resuming = false
        try {
            while (!stop.get() && awaitMicrophone(nextAttemptAt)) {
                yielded.set(false)
                if (stop.get()) break
                if (!MicrophoneRecoveryPolicy.available(audio.mode == AudioManager.MODE_NORMAL, recordingCount())) continue
                if (!keyboardMic.reserveWake(SystemClock.elapsedRealtime())) continue
                val attemptStart = SystemClock.elapsedRealtime()
                try {
                    if (!WakeRuntimePermit.valid(this, actionSession)) { stop.set(true); break }
                    if (stop.get() || yielded.get() || keyboardMic.remaining(SystemClock.elapsedRealtime()) > 0) {
                        requestYield(19L, deferStop = true)
                    } else {
                        val lease = MicrophoneLease.acquire(this, CapturePath.BACKGROUND_WAKE)
                        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.LEASE, (lease != null).bit())
                        if (lease == null) {
                            end("Microphone already in use by Friday", WakeTrialState.BUSY)
                            break
                        }
                        if (!lease.receiptCurrent()) {
                            end("Capture session authority expired", WakeTrialState.LOST)
                            break
                        }
                        lease.use {
                            stage = 2L
                            val keepGoing = { !stop.get() && !yielded.get() && lease.isCurrent() && unlockedInteractive() }
                            val wakeVerifyStart = SystemClock.elapsedRealtime()
                            val wake = models.wake.installed()?.takeIf { models.wake.verifyWhile(it, keepGoing) }
                            val wakeVerifyMs = SystemClock.elapsedRealtime() - wakeVerifyStart
                            if (!keepGoing()) { if (!unlockedInteractive()) suspendForScreen(); return@use }
                            val asrVerifyStart = SystemClock.elapsedRealtime()
                            val asr = models.asr.installed()?.takeIf { models.asr.verifyWhile(it, keepGoing) }
                            val asrVerifyMs = SystemClock.elapsedRealtime() - asrVerifyStart
                            if (!keepGoing()) { if (!unlockedInteractive()) suspendForScreen(); return@use }
                            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.MODEL_VERIFY_TIME, asrVerifyMs, wakeVerifyMs,
                                (wake != null && asr != null).bit())
                            if (wake == null || asr == null) error("Offline model integrity check failed")
                            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.MODEL_CHECK, 1L)
                            stage = 3L
                            if (!MicrophoneRecoveryPolicy.available(audio.mode == AudioManager.MODE_NORMAL, recordingCount())) requestYield(16L)
                            if (keyboardMic.remaining(SystemClock.elapsedRealtime()) > 0) requestYield(19L, deferStop = true)
                            if (!stop.get() && !yielded.get() && lease.isCurrent()) listen(wake, asr, resuming, lease)
                        }
                    }
                } finally {
                    // Both the recorder and kernel microphone lease have been cleaned up.
                    keyboardMic.releaseWake()
                }
                if (stop.get()) break
                if (yielded.get() && !discontinuity.get()) {
                    // listen() has closed recorder, queue, models and acoustic evidence before this point.
                    report.micYields++
                    report.estimatedQueueMillis = 0
                    report.write(WakeTrialState.BUSY)
                    retryDelay = MicrophoneRecoveryPolicy.nextDelay(retryDelay, SystemClock.elapsedRealtime() - attemptStart)
                    nextAttemptAt = SystemClock.elapsedRealtime() + retryDelay
                    deadRecorder.set(false)
                    resuming = true
                    continue
                }
                if (deadRecorder.get() || discontinuity.get()) {
                    if (SystemClock.elapsedRealtime() - attemptStart >= 10_000L) recoveries = 0
                    report.discontinuities++
                    if (++recoveries > 4) {
                        end("Repeated microphone or audio continuity failure", WakeTrialState.LOST)
                        break
                    }
                    report.estimatedQueueMillis = 0
                    report.write(WakeTrialState.RECOVERING)
                    publish("Reconnecting microphone")
                    nextAttemptAt = SystemClock.elapsedRealtime() + (350L shl (recoveries - 1)).coerceAtMost(2800L)
                    deadRecorder.set(false)
                    discontinuity.set(false)
                    resuming = true
                    continue
                }
                break
            }
        } catch (e: Exception) {
            FridayTrace.exception(this, TraceSource.WAKE, e, stage)
            if (!stop.get()) end("Wake trial stopped")
        } catch (e: LinkageError) {
            FridayTrace.exception(this, TraceSource.WAKE, e, stage)
            if (!stop.get()) end("Wake runtime unavailable")
        } finally {
            if (discontinuity.get()) report.discontinuities++
            report.write(if (discontinuity.get()) WakeTrialState.LOST else terminal.get())
            mainExecutor.execute { stopSelf() }
        }
    }

    private fun listen(wake: File, asr: File, resuming: Boolean, lease: MicrophoneLease) {
        captureEnding.set(false)
        val init = SystemClock.elapsedRealtime()
        val detector = StreamingKeyword(wake, WakeCalibrationStore(this).threshold())
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.MODEL_INIT, SystemClock.elapsedRealtime() - init)
        val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val personal = PersonalWakeStore(this).load()?.let { PersonalWakeDetector(it) }
        report.personalProfile = personal != null
        var history = PcmRing(WakeCaptureWindow.SAMPLES)
        var reader: Thread? = null
        var recorder: AudioRecord? = null
        var recordListener: AudioManager.AudioRecordingCallback? = null
        var warmSpeech: StreamingSpeech? = null
        var speechLastUsed = 0L
        val cue = BackgroundWakeCue(this)
        try {
            if (!unlockedInteractive()) { suspendForScreen(); return }
            if (stop.get() || yielded.get() || minimum <= 0) return
            val mic = AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 6400))
            recorder = mic
            activeRecorder.set(mic)
            check(mic.state == AudioRecord.STATE_INITIALIZED)
            if (stop.get() || yielded.get()) return
            val listener = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    if (activeRecorder.get() === mic && !captureEnding.get() && configs.any { it.isClientSilenced }) {
                        FridayTrace.event(this@BackgroundWakeService, TraceSource.WAKE, TraceEvent.MIC_SILENCED)
                        requestYield(17L)
                    }
                }
            }
            recordListener = listener
            mic.registerAudioRecordingCallback(mainExecutor, listener)
            val recorderStart = SystemClock.elapsedRealtime()
            try { mic.startRecording() } catch (e: IllegalStateException) {
                if (yielded.get() || !MicrophoneRecoveryPolicy.available(audio.mode == AudioManager.MODE_NORMAL, recordingCount())) {
                    requestYield(16L); return
                }
                throw e
            }
            if (stop.get() || yielded.get()) return
            check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val captureStartedAt = SystemClock.elapsedRealtime()
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.RECORDER_START, captureStartedAt - recorderStart)
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.MIC_READY, maxOf(minimum, 6400).toLong(), MediaRecorder.AudioSource.MIC.toLong(), (mic.activeRecordingConfiguration?.isClientSilenced == true).bit())
            if (mic.activeRecordingConfiguration?.isClientSilenced == true) {
                FridayTrace.event(this, TraceSource.WAKE, TraceEvent.MIC_SILENCED)
                requestYield(17L); return
            }
            if (recordingCount() > 1) { requestYield(16L); return }
            if (resuming) report.micResumes++
            lastEvent = "Awaiting wake phrase"
            // Stay in PREPARING until the capture reader has supplied a real frame.
            reader = Thread({ capture(mic) }, "friday-wake-capture").also { it.start() }
            var streamOrigin = -1L
            var readinessConfirmed = false
            var firstFrameReported = false
            var heartbeat = SystemClock.elapsedRealtime()
            var traceHeartbeat = heartbeat
            while (!stop.get() && !yielded.get() && lease.isCurrent() && !deadRecorder.get() && !discontinuity.get()) {
                if (!unlockedInteractive()) { suspendForScreen(); break }
                val frame = frames.poll(150, TimeUnit.MILLISECONDS) ?: continue
                try {
                    if (streamOrigin < 0) streamOrigin = frame.firstSample
                    if (frame.firstSample - streamOrigin != history.endSample) {
                        discontinuity.set(true)
                        captureEnding.set(true)
                        break
                    }
                    countFrame(frame)
                    if (!firstFrameReported) {
                        firstFrameReported = true
                        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.FIRST_FRAME,
                            (SystemClock.elapsedRealtime() - captureStartedAt).coerceAtLeast(0), frame.data.size.toLong())
                    }
                    if (!readinessConfirmed) {
                        readinessConfirmed = true
                        lastEvent = "Awaiting wake phrase"
                        report.write(WakeTrialState.LISTENING)
                        publish("Listening for Hey Friday")
                    }
                    history.append(frame.data)
                    val now = SystemClock.elapsedRealtime()
                    if (warmSpeech != null && now - speechLastUsed >= 30_000L) { warmSpeech?.close(); warmSpeech = null }
                    if (now - heartbeat >= 60_000) {
                        report.estimatedQueueMillis = frames.size * 20L
                        report.write(WakeTrialState.LISTENING)
                        heartbeat = now
                    }
                    if (now - traceHeartbeat >= 60_000) {
                        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.KWS_SUMMARY, *detector.traceValues())
                        traceHeartbeat = now
                    }
                    val nativeHit = detector.accept(frame.data, frame.firstSample - streamOrigin)
                    // Validated acoustic profile provides wake evidence; main-process policy decides execution.
                    val personalHit = nativeHit == null && unlockedInteractive() && personal?.accept(frame.data) == true
                    if (nativeHit == null && !personalHit) continue
                    if (personalHit) report.personalDetections++
                    FridayTrace.event(this, TraceSource.WAKE, TraceEvent.WAKE_HIT, history.endSample - history.firstSample)
                    FridayTrace.event(this, TraceSource.WAKE, TraceEvent.KWS_SUMMARY, *detector.traceValues())
                    val session = actionSession
                    report.detections++
                    report.estimatedQueueMillis = frames.size * 20L
                    report.write(WakeTrialState.DETECTED)
                    lastEvent = if (personalHit) "Personal wake detected" else "Wake detected"
                    publish(if (personalHit) "Personal wake — say command now" else "Wake detected — listening")
                    if (unlockedInteractive()) {
                        val result = commandTrial({
                            warmSpeech ?: StreamingSpeech(asr).also { warmSpeech = it }
                        }, history, nativeHit, frame.firstSample + frame.data.size, personalHit, cue::ready)
                        speechLastUsed = SystemClock.elapsedRealtime()
                        if (stop.get() || yielded.get() || deadRecorder.get() || discontinuity.get()) break
                        if (result != null) report.previews++
                        val command = result?.command
                        val requested = command != null && result != null && session != null && session == actionSession && lease.receiptCurrent() &&
                            !stop.get() && !yielded.get() && !deadRecorder.get() && !discontinuity.get() && unlockedInteractive() &&
                            audio.mode == AudioManager.MODE_NORMAL && frames.size <= 25 &&
                            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
                            sendAction(command, session, result.origin)
                        if (requested) report.actionRequests++
                        lastEvent = when {
                            requested -> "Command sent for execution or review"
                            result != null -> "Recognized; direct action not validated or not enabled"
                            else -> "Wake heard; command not validated"
                        }
                        report.write(if (requested) WakeTrialState.ACTION_REQUESTED else if (result != null) WakeTrialState.PREVIEW else WakeTrialState.REJECTED)
                    } else { FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, 3L); lastEvent = "Wake heard; phone locked" }
                    history.clear()
                    detector.nextUtterance()
                    personal?.reset()
                    history = PcmRing(WakeCaptureWindow.SAMPLES)
                    streamOrigin = -1L
                    report.write(WakeTrialState.LISTENING)
                    publish("Listening for Hey Friday")
                } finally {
                    frame.data.fill(0f)
                }
            }
        } finally {
            captureEnding.set(true)
            haltRecorder()
            reader?.join(1000)
            if (reader?.isAlive == true) stop.set(true)
            try { recordListener?.let { recorder?.unregisterAudioRecordingCallback(it) } } catch (_: RuntimeException) { }
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.KWS_SUMMARY, *detector.traceValues())
            try { recorder?.release() } finally {
                try { warmSpeech?.close() } finally { try { detector.close() } finally { try { personal?.close() } finally { cue.close() } } }
            }
            history.clear()
            for (frame in frames) frame.data.fill(0f)
            frames.clear()
        }
    }

    private fun capture(mic: AudioRecord) {
        val pcm = ShortArray(320)
        var sequence = 0L
        val reads = PcmReadPolicy(pcm.size)
        var nonQuiet = 0L
        var peak = 0f
        val signal = CaptureSignal()
        try {
            while (!stop.get() && !captureEnding.get()) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    end("Microphone permission revoked", WakeTrialState.BUSY); break
                }
                val size = mic.read(pcm, reads.filled, pcm.size - reads.filled, AudioRecord.READ_BLOCKING)
                if (size < 0) FridayTrace.event(this, TraceSource.WAKE, TraceEvent.AUDIO_READ_ERROR, size.toLong())
                when (reads.accept(size)) {
                    PcmReadPolicy.Result.MORE -> continue
                    PcmReadPolicy.Result.WAIT -> { Thread.sleep(8); continue }
                    PcmReadPolicy.Result.DEAD -> {
                        if (!stop.get() && !captureEnding.get()) deadRecorder.set(true)
                        break
                    }
                    PcmReadPolicy.Result.STALLED, PcmReadPolicy.Result.ERROR -> {
                        if (!stop.get() && !captureEnding.get()) deadRecorder.set(true)
                        break
                    }
                    PcmReadPolicy.Result.FRAME -> Unit
                }
                if (!stop.get() && !captureEnding.get()) {
                    val converted = FloatArray(pcm.size)
                    Pcm16FrameConverter.convert(pcm, converted)
                    val frame = Frame(sequence, converted)
                    sequence += pcm.size
                    signal.observe(pcm)
                    val level = frame.data.maxOf { abs(it) }
                    peak = maxOf(peak, level)
                    if (level >= 0.012f) nonQuiet++
                    if (sequence % 960_000L == 0L) {
                        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.AUDIO_SUMMARY, sequence, nonQuiet, (peak * 1000).toLong(), reads.partialReads, reads.emptyReads)
                        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.SIGNAL, *signal.values())
                    }
                    if (!frames.offer(frame)) {
                        frame.data.fill(0f)
                        discontinuity.set(true)
                        captureEnding.set(true)
                        break
                    }
                }
            }
        } catch (e: RuntimeException) {
            FridayTrace.exception(this, TraceSource.WAKE, e, 5L)
            if (!stop.get() && !captureEnding.get()) end("Audio capture stopped")
        } finally {
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.AUDIO_SUMMARY, sequence, nonQuiet, (peak * 1000).toLong(), reads.partialReads, reads.emptyReads)
            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.SIGNAL, *signal.values())
            pcm.fill(0)
        }
    }

    private fun unlockedInteractive(): Boolean {
        val lock = getSystemService(KeyguardManager::class.java) ?: return false
        return !lock.isDeviceLocked && !lock.isKeyguardLocked && thermal.isInteractive
    }

    private fun countFrame(frame: Frame) {
        report.frames++
        if (frame.data.any { abs(it) >= 0.012f }) report.nonQuietFrames++
    }

    private data class TrialResult(val command: WakeBackgroundTask?, val origin: WakeCommandOrigin)

    private fun commandTrial(speech: () -> StreamingSpeech, history: PcmRing, hit: WakeDetection?, nextSample: Long, personalOnly: Boolean, readyCue: () -> Unit): TrialResult? {
        // The result must correspond to the contiguous capture ring, not native
        // segment-local token timestamps. Keep the strict full-wake ASR gate.
        val onset = if (personalOnly) history.endSample else hit?.let { WakeCaptureWindow.retainedStart(it, history) }
            ?: run { FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, 4L); return null }
        val retained = FloatArray(WakeCaptureWindow.SAMPLES)
        val count = if (personalOnly) 0 else history.copyFrom(onset, retained) ?: return null
        return try {
            val init = SystemClock.elapsedRealtime()
            val engine = speech()
            engine.nextUtterance()
            engine.clearTraceCounters()
            run {
                FridayTrace.event(this, TraceSource.WAKE, TraceEvent.HANDOVER, count.toLong(), frames.size.toLong(), SystemClock.elapsedRealtime() - init)
                if (count > 0) {
                    val seed = retained.copyOf(count)
                    try { engine.accept(seed) } finally { seed.fill(0f) }
                }
                var gate = SemanticEndpointer()
                var verifiedIsolatedWake = false
                var freshCommand = personalOnly
                if (personalOnly) readyCue()
                var deadline = SystemClock.elapsedRealtime() + 10_000
                var expected = nextSample
                var prepareFrames = 0
                while (!stop.get() && !yielded.get() && !deadRecorder.get() && !discontinuity.get() && SystemClock.elapsedRealtime() < deadline && unlockedInteractive()) {
                    val frame = frames.poll(150, TimeUnit.MILLISECONDS) ?: continue
                    try {
                        if (frame.firstSample != expected) {
                            discontinuity.set(true); captureEnding.set(true); return null
                        }
                        expected += frame.data.size
                        countFrame(frame)
                        engine.accept(frame.data)
                        gate.frame(frame.data)
                        if (++prepareFrames % 5 == 0) {
                            val raw = engine.text()
                            gate.prepare(if (freshCommand) raw else WakeTrialCommand.trialText(raw, personalOnly, verifiedIsolatedWake), 100)
                        }
                        val endpoint = engine.endpoint()
                        // Support a separately spoken native wake phrase without finalizing it as a command.
                        // Exact independent ASR wake + stable silence is required before a fresh command stream.
                        if (!freshCommand && gate.stableQuietEndpoint(endpoint, 600)) {
                            val raw = engine.text()
                            if (WakeTrialCommand.isWakeOnly(raw) || WakeDispatchPolicy.canRetryAfterWake(raw)) {
                                verifiedIsolatedWake = WakeTrialCommand.isWakeOnly(raw)
                                freshCommand = true
                                engine.nextUtterance()
                                gate = SemanticEndpointer()
                                prepareFrames = 0
                                deadline = SystemClock.elapsedRealtime() + 8_000L
                                publish("Wake detected — say command now")
                                readyCue()
                                continue
                            }
                        }
                        if (prepareFrames % 50 == 0 || gate.mayFinish(endpoint)) {
                            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.ENDPOINT, *gate.traceValues(endpoint))
                            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.ASR_SUMMARY, *engine.traceValues())
                        }
                        if (gate.mayFinish(endpoint)) {
                            val raw = engine.text()
                            val full = !personalOnly && (verifiedIsolatedWake || (!freshCommand && WakeTrialCommand.fullCommand(raw) != null))
                            val parsed = gate.stableFinal(if (freshCommand) raw else WakeTrialCommand.trialText(raw, personalOnly, verifiedIsolatedWake), endpoint)
                            FridayTrace.event(this, TraceSource.WAKE, TraceEvent.FINAL, raw.isNotBlank().bit(), (parsed != null).bit(), (parsed != null).bit(), full.bit())
                            if (parsed == null) return null
                            val origin = when {
                                personalOnly -> WakeCommandOrigin.PERSONAL
                                full -> WakeCommandOrigin.NATIVE_VERIFIED
                                else -> WakeCommandOrigin.REVIEW_ONLY
                            }
                            return TrialResult(WakeBackgroundTask.from(parsed), origin)
                        }
                    } finally {
                        frame.data.fill(0f)
                    }
                }
                FridayTrace.event(this, TraceSource.WAKE, TraceEvent.ENDPOINT, *gate.traceValues(engine.endpoint()))
                FridayTrace.event(this, TraceSource.WAKE, TraceEvent.ASR_SUMMARY, *engine.traceValues())
                FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, 5L)
                null
            }
        } finally {
            retained.fill(0f)
        }
    }

    private fun sendAction(command: WakeBackgroundTask, session: String, origin: WakeCommandOrigin): Boolean = try {
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.ACTION_REQUEST)
        sendBroadcast(Intent(this, WakeActionReceiver::class.java).setAction(WakeActionReceiver.ACTION)
            .putExtra("kind", command.kind).putExtra("value", command.value).putExtra("argument", command.argument)
            .putExtra("session", session).putExtra("origin", origin.name).putExtra("issued", SystemClock.elapsedRealtime()))
        true
    } catch (_: RuntimeException) { false }

    private fun notification(title: String) = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_friday_notification)
        .setContentTitle(title)
        .setContentText(lastEvent)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .addAction(Notification.Action.Builder(null, "Turn Friday off",
            PendingIntent.getBroadcast(this, 16, Intent(this, StopWakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)).build())
        .build()

    private fun publish(title: String) {
        if (!stop.get() && unlockedInteractive()) getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(title))
    }

    private fun haltRecorder() {
        try { activeRecorder.getAndSet(null)?.stop() } catch (_: RuntimeException) { }
    }

    private fun end(reason: String, state: WakeTrialState = WakeTrialState.STOPPED) {
        val code = when (reason) {
            "Microphone or thermal resources unavailable" -> 6L
            "Microphone already in use by Friday" -> 7L
            "Microphone disconnected — restart Friday" -> 8L
            "Wake trial stopped" -> 9L
            "Wake runtime unavailable" -> 10L
            "Audio continuity lost" -> 11L
            "Microphone permission revoked" -> 12L
            "Microphone unavailable" -> 13L
            "Audio capture stopped" -> 14L
            "Paused for thermal pressure" -> 15L
            "Microphone yielded to another audio session" -> 16L
            "Microphone silenced by Android" -> 17L
            "Paused for memory pressure" -> 18L
            else -> 0L
        }
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.STOP_REASON, code)
        terminal.set(state)
        publish(reason)
        stop.set(true)
        captureEnding.set(true)
        availability.offer(Unit)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL && level < android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) end("Paused for memory pressure", WakeTrialState.LIMITED)
    }

    override fun onDestroy() {
        FridayTrace.event(this, TraceSource.WAKE, TraceEvent.DESTROY)
        stop.set(true)
        availability.offer(Unit)
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: RuntimeException) {}
            screenReceiverRegistered = false
        }
        if (keyboardReceiverRegistered) {
            try { unregisterReceiver(keyboardReceiver) } catch (_: RuntimeException) {}
            keyboardReceiverRegistered = false
        }
        // Worker releases the recorder; no synchronous AudioRecord.stop on service main thread.
        if (worker != null) {
            audio.removeOnModeChangedListener(modeListener)
            audio.unregisterAudioRecordingCallback(availabilityListener)
            thermal.removeThermalStatusListener(thermalListener)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        internal const val START = "com.mangoloads.siri.START_WAKE_TRIAL"
        private const val CHANNEL = "friday-wake-trial"
        private const val NOTIFICATION_ID = 91
    }
}

class StopWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) { FridayPower(context).setEnabled(false) }
}
