package com.mangoloads.siri

import android.Manifest
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.service.voice.VoiceInteractionService
import android.content.ComponentName

/** User intent lives in the main process. No microphone service or decoder while screen off/locked. */
internal object WakeLifecycle {
    private var lastStart = -10_000L
    private fun prefs(c: Context) = c.getSharedPreferences("friday-wake-intent", Context.MODE_PRIVATE)
    fun wanted(c: Context) = prefs(c).getBoolean("wanted", false)
    fun setWanted(c: Context, enabled: Boolean) = prefs(c).edit().putBoolean("wanted", enabled).commit()

    fun awake(c: Context): Boolean {
        val lock = c.getSystemService(KeyguardManager::class.java) ?: return false
        return allowed(c.getSystemService(PowerManager::class.java)?.isInteractive == true,
            lock.isDeviceLocked, lock.isKeyguardLocked)
    }
    fun allowed(interactive: Boolean, deviceLocked: Boolean, keyguardLocked: Boolean) =
        interactive && !deviceLocked && !keyguardLocked

    @Suppress("DEPRECATION")
    fun running(c: Context): Boolean = try {
        c.getSystemService(ActivityManager::class.java)?.getRunningServices(Int.MAX_VALUE)?.any {
            it.service.packageName == c.packageName && it.service.className == BackgroundWakeService::class.java.name
        } == true
    } catch (_: RuntimeException) { false }

    /** All callers are in the main process. User-selected assistant is the only background restart path. */
    fun resume(c: Context, fromUnlock: Boolean = false): Boolean {
        if (!wanted(c) || !FridayPower(c).enabled || !awake(c)) return false
        if (fromUnlock && !VoiceInteractionService.isActiveService(c, ComponentName(c, FridayAssistantService::class.java))) return false
        if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            (c.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: Int.MAX_VALUE) >= PowerManager.THERMAL_STATUS_SEVERE) return false
        val models = WakeModelFiles(c)
        if (models.asr.installed() == null || models.wake.installed() == null) return false
        val now = SystemClock.elapsedRealtime()
        if (running(c)) return true
        if (now - lastStart < 2000L) return false
        // Do not restart while an explicit foreground capture owns the lease.
        val probe = try { MicrophoneLease.acquire(c, CapturePath.LIFECYCLE_PROBE) } catch (_: Exception) { null } ?: return false
        probe.close()
        val session = HandsFreeTrial.begin(c) ?: return false
        return try {
            lastStart = now
            c.startForegroundService(Intent(c, BackgroundWakeService::class.java).setAction(BackgroundWakeService.START)
                .putExtra("action-session", session))
            true
        } catch (_: RuntimeException) { HandsFreeTrial.revoke(c); false }
    }

    fun suspend(c: Context, session: String? = null) {
        if (session != null && !HandsFreeTrial.sessionCurrent(c, session)) return
        lastStart = -10_000L
        HandsFreeTrial.revoke(c)
        c.stopService(Intent(c, BackgroundWakeService::class.java))
    }
}

class WakeLifecycleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            LOCK -> {
                val session = intent.getStringExtra("session")
                if (session != null) WakeLifecycle.suspend(context, session)
                else if (!WakeLifecycle.awake(context)) WakeLifecycle.suspend(context)
            }
            UNLOCK -> {
                // The OS-bound default assistant sends a single event; no polling, alarm or wakelock.
                if (WakeLifecycle.awake(context)) {
                    WakeLifecycle.resume(context, fromUnlock = true)
                    // Two bounded retries cover rapid lock/unlock before old native cleanup finishes.
                    val app = context.applicationContext
                    val handler = android.os.Handler(android.os.Looper.getMainLooper())
                    for (delay in listOf(500L, 2500L)) handler.postDelayed({
                        if (WakeLifecycle.awake(app) && WakeLifecycle.wanted(app)) WakeLifecycle.resume(app, fromUnlock = true)
                    }, delay)
                }
            }
        }
    }
    companion object {
        const val LOCK = "com.mangoloads.siri.SCREEN_SUSPEND"
        const val UNLOCK = "com.mangoloads.siri.SCREEN_RESUME"
    }
}
