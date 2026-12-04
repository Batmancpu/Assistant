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
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.IBinder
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
    private val captureEnding = AtomicBoolean(false)
    private val terminal = AtomicReference(WakeTrialState.STOPPED)
    private val activeRecorder = AtomicReference<AudioRecord?>()
    private val frames = ArrayBlockingQueue<Frame>(100)
    private var worker: Thread? = null
    @Volatile private var actionSession: String? = null
    @Volatile private var lastEvent = "Awaiting wake phrase"
    private val report by lazy { WakeRuntimeReport(this) }
    private val audio by lazy { requireNotNull(getSystemService(AudioManager::class.java)) }
    private val thermal by lazy { requireNotNull(getSystemService(PowerManager::class.java)) }
    private val thermalListener = PowerManager.OnThermalStatusChangedListener {
        if (it >= PowerManager.THERMAL_STATUS_SEVERE) end("Paused for thermal pressure", WakeTrialState.LIMITED)
    }
    private val modeListener = AudioManager.OnModeChangedListener {
        if (it != AudioManager.MODE_NORMAL) end("Microphone yielded to another audio session", WakeTrialState.BUSY)
    }
    private val recordListener = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            if (configs.any { it.isClientSilenced }) end("Microphone silenced by Android", WakeTrialState.BUSY)
        }
    }
    private data class Frame(val firstSample: Long, val data: FloatArray)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != START ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        actionSession = intent?.getStringExtra("action-session")
        if (worker != null) return START_NOT_STICKY
        val notifications = requireNotNull(getSystemService(NotificationManager::class.java))
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Friday wake trial", NotificationManager.IMPORTANCE_LOW))
        if (!notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification("Preparing microphone"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: RuntimeException) {
            stopSelf()
            return START_NOT_STICKY
        }
        report.write(WakeTrialState.PREPARING)
        audio.addOnModeChangedListener(mainExecutor, modeListener)
        thermal.addThermalStatusListener(mainExecutor, thermalListener)
        worker = Thread(::runTrial, "friday-wake-decoder").also { it.start() }
        return START_NOT_STICKY
    }

    private fun runTrial() {
        try {
            if (audio.mode != AudioManager.MODE_NORMAL || thermal.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                end("Microphone or thermal resources unavailable")
                return
            }
            val lease = MicrophoneLease.acquire(this)
            if (lease == null) {
                end("Microphone already in use by Friday", WakeTrialState.BUSY)
                return
            }
            lease.use {
                val models = WakeModelFiles(this)
                val wake = models.wake.installed()?.takeIf(models.wake::verify) ?: error("Wake model unavailable")
                val asr = models.asr.installed()?.takeIf(models.asr::verify) ?: error("Speech model unavailable")
                listen(wake, asr)
                // One recovery only for a dead native recorder. Discard all old
                // samples, streams and pending command evidence before reopening.
                if (deadRecorder.get() && !stop.get() && !discontinuity.get() &&
                    audio.mode == AudioManager.MODE_NORMAL &&
                    thermal.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE &&
                    checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    report.discontinuities++
                    report.write(WakeTrialState.RECOVERING)
                    publish("Reconnecting microphone")
                    Thread.sleep(200)
                    if (!stop.get() && audio.mode == AudioManager.MODE_NORMAL &&
                        thermal.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE &&
                        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        deadRecorder.set(false)
                        listen(wake, asr)
                    }
                }
                if (deadRecorder.get() && !stop.get()) end("Microphone disconnected — restart Friday", WakeTrialState.BUSY)
            }
        } catch (_: Exception) {
            if (!stop.get()) end("Wake trial stopped")
        } catch (_: LinkageError) {
            if (!stop.get()) end("Wake runtime unavailable")
        } finally {
            if (discontinuity.get()) report.discontinuities++
            report.write(if (discontinuity.get()) WakeTrialState.LOST else terminal.get())
            mainExecutor.execute { stopSelf() }
        }
    }

    private fun listen(wake: File, asr: File) {
        captureEnding.set(false)
        val detector = StreamingKeyword(wake, WakeCalibrationStore(this).threshold())
        val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        var history = PcmRing(WakeCaptureWindow.SAMPLES)
        var reader: Thread? = null
        var recorder: AudioRecord? = null
        try {
            if (stop.get() || minimum <= 0) return
            val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 6400))
            recorder = mic
            activeRecorder.set(mic)
            check(mic.state == AudioRecord.STATE_INITIALIZED && !stop.get())
            mic.registerAudioRecordingCallback(mainExecutor, recordListener)
            mic.startRecording()
            check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            if (mic.activeRecordingConfiguration?.isClientSilenced == true) return
            report.write(WakeTrialState.LISTENING)
            publish("Listening for Hey Friday")
            reader = Thread({ capture(mic) }, "friday-wake-capture").also { it.start() }
            var streamOrigin = -1L
            var heartbeat = SystemClock.elapsedRealtime()
            while (!stop.get() && !deadRecorder.get()) {
                val frame = frames.poll(150, TimeUnit.MILLISECONDS) ?: continue
                try {
                    if (streamOrigin < 0) streamOrigin = frame.firstSample
                    if (frame.firstSample - streamOrigin != history.endSample) {
                        discontinuity.set(true)
                        end("Audio continuity lost", WakeTrialState.LOST)
                        break
                    }
                    countFrame(frame)
                    history.append(frame.data)
                    val now = SystemClock.elapsedRealtime()
                    if (now - heartbeat >= 10_000) {
                        report.estimatedQueueMillis = frames.size * 20L
                        report.write(WakeTrialState.LISTENING)
                        heartbeat = now
                    }
                    val hit = detector.accept(frame.data, frame.firstSample - streamOrigin) ?: continue
                    val session = actionSession
                    report.detections++
                    report.estimatedQueueMillis = frames.size * 20L
                    report.write(WakeTrialState.DETECTED)
                    lastEvent = "Wake detected"
                    publish("Wake detected — listening")
                    if (unlockedInteractive()) {
                        val result = commandTrial(asr, history, hit, frame.firstSample + frame.data.size)
                        if (stop.get() || deadRecorder.get()) break
                        if (result != null) report.previews++
                        val direct = result?.direct
                        val requested = direct != null && session != null && session == actionSession &&
                            !stop.get() && !deadRecorder.get() && !discontinuity.get() && unlockedInteractive() &&
                            audio.mode == AudioManager.MODE_NORMAL && frames.size <= 25 &&
                            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
                            sendAction(direct, session)
                        if (requested) report.actionRequests++
                        lastEvent = when {
                            requested -> "Command passed to device controls"
                            result != null -> "Recognized; direct action not validated or not enabled"
                            else -> "Wake heard; command not validated"
                        }
                        report.write(if (requested) WakeTrialState.ACTION_REQUESTED else if (result != null) WakeTrialState.PREVIEW else WakeTrialState.REJECTED)
                    } else lastEvent = "Wake heard; phone locked"
                    history.clear()
                    detector.nextUtterance()
                    history = PcmRing(WakeCaptureWindow.SAMPLES)
                    streamOrigin = -1L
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
            try { recorder?.unregisterAudioRecordingCallback(recordListener) } catch (_: RuntimeException) { }
            try { recorder?.release() } finally { detector.close() }
            history.clear()
            for (frame in frames) frame.data.fill(0f)
            frames.clear()
        }
    }

    private fun capture(mic: AudioRecord) {
        val pcm = ShortArray(320)
        var sequence = 0L
        val reads = PcmReadPolicy(pcm.size)
        try {
            while (!stop.get() && !captureEnding.get()) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    end("Microphone permission revoked", WakeTrialState.BUSY); break
                }
                val size = mic.read(pcm, reads.filled, pcm.size - reads.filled, AudioRecord.READ_BLOCKING)
                when (reads.accept(size)) {
                    PcmReadPolicy.Result.MORE -> continue
                    PcmReadPolicy.Result.WAIT -> { Thread.sleep(8); continue }
                    PcmReadPolicy.Result.DEAD -> {
                        if (!stop.get() && !captureEnding.get()) deadRecorder.set(true)
                        break
                    }
                    PcmReadPolicy.Result.STALLED, PcmReadPolicy.Result.ERROR -> {
                        if (!stop.get() && !captureEnding.get()) end("Microphone unavailable", WakeTrialState.BUSY)
                        break
                    }
                    PcmReadPolicy.Result.FRAME -> Unit
                }
                if (!stop.get() && !captureEnding.get()) {
                    val frame = Frame(sequence, FloatArray(pcm.size) { pcm[it] / 32768f })
                    sequence += pcm.size
                    if (!frames.offer(frame)) {
                        frame.data.fill(0f)
                        discontinuity.set(true)
                        end("Audio continuity lost")
                        break
                    }
                }
            }
        } catch (_: RuntimeException) {
            if (!stop.get() && !captureEnding.get()) end("Audio capture stopped")
        } finally {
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

    private data class TrialResult(val direct: WakeTrialCommand?)

    private fun commandTrial(asr: File, history: PcmRing, hit: WakeDetection, nextSample: Long): TrialResult? {
        // The result must correspond to the contiguous capture ring, not native
        // segment-local token timestamps. Keep the strict full-wake ASR gate.
        val onset = WakeCaptureWindow.retainedStart(hit, history) ?: return null
        val retained = FloatArray(WakeCaptureWindow.SAMPLES)
        val count = history.copyFrom(onset, retained) ?: return null
        return try {
            StreamingSpeech(asr).use { engine ->
                if (count > 0) {
                    val seed = retained.copyOf(count)
                    try { engine.accept(seed) } finally { seed.fill(0f) }
                }
                val gate = SemanticEndpointer()
                val deadline = SystemClock.elapsedRealtime() + 10_000
                var expected = nextSample
                var prepareFrames = 0
                while (!stop.get() && !deadRecorder.get() && SystemClock.elapsedRealtime() < deadline && unlockedInteractive()) {
                    val frame = frames.poll(150, TimeUnit.MILLISECONDS) ?: continue
                    try {
                        if (frame.firstSample != expected) {
                            discontinuity.set(true); end("Audio continuity lost", WakeTrialState.LOST); return null
                        }
                        expected += frame.data.size
                        countFrame(frame)
                        engine.accept(frame.data)
                        gate.frame(frame.data.maxOf { abs(it) })
                        if (++prepareFrames % 5 == 0) {
                            val raw = engine.text()
                            gate.prepare(WakeTrialCommand.fullCommand(raw) ?: WakeTail.command(raw), 100)
                        }
                        val endpoint = engine.endpoint()
                        if (gate.mayFinish(endpoint)) {
                            val raw = engine.text()
                            val full = WakeTrialCommand.fullCommand(raw)
                            val parsed = gate.stableFinal(full ?: WakeTail.command(raw), endpoint)
                                ?: return null
                            return TrialResult(if (full != null) WakeTrialCommand.from(parsed) else null)
                        }
                    } finally {
                        frame.data.fill(0f)
                    }
                }
                null
            }
        } finally {
            retained.fill(0f)
        }
    }

    private fun sendAction(command: WakeTrialCommand, session: String): Boolean = try {
        sendBroadcast(Intent(this, WakeActionReceiver::class.java).setAction(WakeActionReceiver.ACTION)
            .putExtra("kind", command.kind).putExtra("value", command.value)
            .putExtra("session", session).putExtra("issued", SystemClock.elapsedRealtime()))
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
        if (!stop.get()) getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(title))
    }

    private fun haltRecorder() {
        try { activeRecorder.getAndSet(null)?.stop() } catch (_: RuntimeException) { }
    }

    private fun end(reason: String, state: WakeTrialState = WakeTrialState.STOPPED) {
        terminal.set(state)
        publish(reason)
        stop.set(true)
        haltRecorder()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL && level < android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) end("Paused for memory pressure", WakeTrialState.LIMITED)
    }

    override fun onDestroy() {
        stop.set(true)
        haltRecorder()
        if (worker != null) {
            audio.removeOnModeChangedListener(modeListener)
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
