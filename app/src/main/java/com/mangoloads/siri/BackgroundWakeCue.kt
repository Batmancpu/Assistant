package com.mangoloads.siri
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool

/** Optional approved ready cue, never while locked and never for continuous native wake speech. */
internal class BackgroundWakeCue(private val context: Context) : AutoCloseable {
    @Volatile private var ready = false
    private var pool: SoundPool? = null
    private var sample = 0
    init {
        if (context.getSharedPreferences("friday-feedback", Context.MODE_PRIVATE).getBoolean("sound", false)) {
            try {
                val next = SoundPool.Builder().setMaxStreams(1)
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
                pool = next
                next.setOnLoadCompleteListener { source, id, status -> if (source === pool && id == sample && status == 0) ready = true }
                sample = next.load(context, R.raw.friday_activate, 1)
            } catch (_: RuntimeException) { close() }
        }
    }
    fun ready() {
        if (!ready || !WakeLifecycle.awake(context)) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL ||
            audio.isMusicActive || context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
        try { pool?.play(sample, 0.35f, 0.35f, 1, 0, 1f) } catch (_: RuntimeException) {}
    }
    override fun close() { ready = false; try { pool?.release() } catch (_: RuntimeException) {}; pool = null }
}
