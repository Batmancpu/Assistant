package com.mangoloads.siri

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.view.HapticFeedbackConstants
import android.view.View
import android.os.SystemClock

internal enum class FridayCue(val soundId: Int, val haptic: Int) {
    MANUAL(R.raw.friday_activate, HapticFeedbackConstants.CONTEXT_CLICK),
    WAKE(0, HapticFeedbackConstants.CONFIRM),
    DISMISS(R.raw.friday_dismiss, HapticFeedbackConstants.CLOCK_TICK),
    SUCCESS(R.raw.friday_success, HapticFeedbackConstants.CONFIRM),
    CANCEL(R.raw.friday_cancel, HapticFeedbackConstants.REJECT),
    ERROR(R.raw.friday_error, HapticFeedbackConstants.REJECT)
}

internal class FridayFeedback(private val context: Context) {
    private val prefs = context.getSharedPreferences("friday-feedback", Context.MODE_PRIVATE)
    val soundEnabled get() = prefs.getBoolean("sound", false)
    val hapticsEnabled get() = prefs.getBoolean("haptics", true)
    private var pool: SoundPool? = null
    private val samples = mutableMapOf<FridayCue, Int>()
    private val ready = mutableSetOf<Int>()
    private var lastCue: FridayCue? = null
    private var lastTime = 0L

    fun toggleSound() {
        prefs.edit().putBoolean("sound", !soundEnabled).apply()
        if (soundEnabled) prepare() else close()
    }

    fun toggleHaptics() { prefs.edit().putBoolean("haptics", !hapticsEnabled).apply() }

    fun prepare() {
        if (!soundEnabled || pool != null) return
        val next = SoundPool.Builder().setMaxStreams(1)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        pool = next
        next.setOnLoadCompleteListener { source, sample, status ->
            if (source === pool && status == 0) ready.add(sample)
        }
        for (cue in FridayCue.entries) if (cue.soundId != 0) samples[cue] = next.load(context, cue.soundId, 1)
    }

    fun cue(view: View, cue: FridayCue, allowSound: Boolean = true) {
        val now = SystemClock.elapsedRealtime()
        if (cue == lastCue && now - lastTime < 250) return
        lastCue = cue
        lastTime = now
        if (hapticsEnabled) view.performHapticFeedback(cue.haptic)
        if (!soundEnabled || !allowSound) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val interrupts = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL ||
            audio.isMusicActive || interrupts != NotificationManager.INTERRUPTION_FILTER_ALL) return
        val sample = samples[cue]?.takeIf { it in ready } ?: return
        pool?.play(sample, 0.55f, 0.55f, 1, 0, 1f)
    }

    fun pause() { pool?.autoPause() }

    fun close() {
        pool?.release()
        pool = null
        ready.clear()
        samples.clear()
    }
}
