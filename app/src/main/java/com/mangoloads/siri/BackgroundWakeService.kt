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
    private val terminal = AtomicReference(WakeTrialState.STOPPED)
    private val activeRecorder = AtomicReference<AudioRecord?>()
    private val frames = ArrayBlockingQueue<Frame>(100)
    private var worker: Thread? = null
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
        if (worker != null) return START_NOT_STICKY
        if (intent?.action != START ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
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
        val detector = StreamingKeyword(wake, WakeCalibrationStore(this).threshold())
        val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        var history = PcmRing(16_000)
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
            while (!stop.get()) {
                val frame = frames.poll(150, TimeUnit.MILLISECONDS) ?: continue
                try {
                    if (streamOrigin < 0) streamOrigin = frame.firstSample
                    history.append(frame.data)
                    val hit = detector.accept(frame.data, frame.firstSample - streamOrigin) ?: continue
                    report.detections++
                    report.estimatedQueueMillis = frames.size * 20L
                    report.write(WakeTrialState.DETECTED)
                    val unlocked = getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
                    if (unlocked) {
                        val received = commandTrial(asr, history, hit.retainedSample)
                        if (stop.get()) break
                        if (received) report.previews++
                        report.write(if (received) WakeTrialState.PREVIEW else WakeTrialState.REJECTED)
                        publish(if (received) "Wake command preview received" else "Wake command not validated")
                    }
                    history.clear()
                    detector.reset()
                    history = PcmRing(16_000)
                    streamOrigin = -1L
                    publish("Listening for Hey Friday")
                } finally {
                    frame.data.fill(0f)
                }
            }
        } finally {
            stop.set(true)
            haltRecorder()
            reader?.join(1000)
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
        var used = 0
        try {
            while (!stop.get()) {
                val size = mic.read(pcm, used, pcm.size - used, AudioRecord.READ_BLOCKING)
                if (size <= 0) {
                    if (!stop.get()) end("Microphone unavailable")
                    break
                }
                used += size
                if (used == pcm.size) {
                    val frame = Frame(sequence, FloatArray(pcm.size) { pcm[it] / 32768f })
                    sequence += pcm.size
                    used = 0
                    if (!frames.offer(frame)) {
                        frame.data.fill(0f)
                        discontinuity.set(true)
                        end("Audio continuity lost")
                        break
                    }
                }
            }
        } catch (_: RuntimeException) {
            if (!stop.get()) end("Audio capture stopped")
        } finally {
            pcm.fill(0)
        }
    }

    private fun commandTrial(asr: File, history: PcmRing, onset: Long): Boolean {
        val retained = FloatArray(16_000)
        val count = history.copyFrom(onset, retained) ?: return false
        return try {
            StreamingSpeech(asr).use { engine ->
                if (count > 0) {
                    val seed = retained.copyOf(count)
                    try { engine.accept(seed) } finally { seed.fill(0f) }
                }
                val gate = SemanticEndpointer()
                val deadline = SystemClock.elapsedRealtime() + 10_000
                while (!stop.get() && SystemClock.elapsedRealtime() < deadline &&
                    getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false) {
                    val frame = frames.poll(150, TimeUnit.MILLISECONDS) ?: continue
                    try {
                        engine.accept(frame.data)
                        gate.frame(frame.data.maxOf { abs(it) })
                        if (frame.firstSample % 1600L == 0L) gate.prepare(WakeTail.command(engine.text()), 100)
                        if (gate.mayFinish(engine.endpoint())) {
                            return NativeCommandParser.parse(WakeTail.command(engine.text())) != null
                        }
                    } finally {
                        frame.data.fill(0f)
                    }
                }
                false
            }
        } finally {
            retained.fill(0f)
        }
    }

    private fun notification(title: String) = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_friday_notification)
        .setContentTitle(title)
        .setContentText("Friday · background wake trial")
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
