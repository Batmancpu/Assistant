package com.mangoloads.siri

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import java.util.UUID

/** Main-process, non-exported execution boundary. No raw speech crosses processes. */
internal object HandsFreeTrial {
    private const val PREFS = "friday-hands-free-trial"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun begin(context: Context): String? {
        val token = UUID.randomUUID().toString()
        return token.takeIf { prefs(context).edit().putString("session", token).putLong("last-issue", 0).remove("outcome").remove("manual-resume").commit() }
    }

    fun revoke(context: Context) {
        prefs(context).edit().remove("session").remove("last-issue").remove("manual-resume").commit()
    }

    /** Revoke old wake action authority before yielding the recorder. A resume permit is one-shot. */
    fun pauseForManual(context: Context, wasRunning: Boolean): String? {
        val p = prefs(context)
        val permit = if (wasRunning && p.getString("session", null) != null) UUID.randomUUID().toString() else null
        val editor = p.edit().remove("session").remove("last-issue").remove("manual-resume")
        if (permit != null) editor.putString("manual-resume", permit)
        return permit.takeIf { editor.commit() }
    }

    fun consumeManualResume(context: Context, permit: String?): Boolean {
        val p = prefs(context)
        if (!ManualWakeResumePolicy.matches(permit, p.getString("manual-resume", null))) return false
        return p.edit().remove("manual-resume").commit()
    }

    fun consume(context: Context, session: String?, issued: Long): Boolean {
        val p = prefs(context)
        val blocked = when {
            session == null || p.getString("session", null) != session -> 1L
            !FridayPower(context).enabled -> 2L
            !WakeTrialCommand.fresh(issued, SystemClock.elapsedRealtime(), p.getLong("last-issue", 0)) -> 3L
            else -> 0L
        }
        if (blocked != 0L) { FridayTrace.event(context, TraceSource.ACTION, TraceEvent.ACTION_BLOCK, blocked); return false }
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return false
        if (keyguard.isDeviceLocked || keyguard.isKeyguardLocked ||
            context.getSystemService(PowerManager::class.java)?.isInteractive != true ||
            context.getSystemService(android.media.AudioManager::class.java)?.mode != android.media.AudioManager.MODE_NORMAL ||
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            FridayTrace.event(context, TraceSource.ACTION, TraceEvent.ACTION_BLOCK, 4L); return false
        }
        // Consume before execution; no retries after an uncertain side effect.
        return p.edit().putLong("last-issue", issued).commit()
    }

    enum class Outcome(val label: String) {
        TIMER_STARTED("Timer started"), TIMER_UNAVAILABLE("Timer or alert permissions unavailable"),
        SETTING_UPDATED("Brightness updated"), SETTING_UNAVAILABLE("Brightness unavailable — check permission or adaptive brightness"),
        ACTION_REJECTED("Trial action rejected"), ACTION_UNCERTAIN("Action outcome unverified")
    }

    fun report(context: Context, outcome: Outcome) {
        prefs(context).edit().putString("outcome", outcome.name).apply()
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled() || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            val channel = "friday-trial-result"
            manager.createNotificationChannel(NotificationChannel(channel, "Friday action results", NotificationManager.IMPORTANCE_LOW))
            manager.notify(92, Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_friday_notification)
                .setContentTitle(outcome.label)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setTimeoutAfter(8000L).setAutoCancel(true).build())
        } catch (_: RuntimeException) {}
    }

    fun summary(context: Context): String {
        val outcome = prefs(context).getString("outcome", null)?.let { value ->
            Outcome.entries.firstOrNull { it.name == value }
        }
        return "Hands-free last action: " + (outcome?.label ?: "none recorded")
    }
}

internal object ManualWakeResumePolicy {
    fun matches(permit: String?, stored: String?): Boolean = permit != null && permit == stored
    fun eligible(acquired: Boolean, waiting: Boolean, visible: Boolean, enabled: Boolean,
                 permitted: Boolean, normalAudio: Boolean, cool: Boolean): Boolean =
        acquired && waiting && visible && enabled && permitted && normalAudio && cool
}

class WakeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val command = WakeTrialCommand(intent.getStringExtra("kind").orEmpty(), intent.getIntExtra("value", -1))
        val accepted = command.valid() && HandsFreeTrial.consume(context, intent.getStringExtra("session"), intent.getLongExtra("issued", -1L))
        FridayTrace.event(context, TraceSource.ACTION, TraceEvent.ACTION_AUTH, accepted.bit())
        if (!accepted) return
        val outcome = DirectLocalActions.execute(context, command).outcome
        HandsFreeTrial.report(context, outcome)
    }
    companion object {
        internal const val ACTION = "com.mangoloads.siri.WAKE_TRIAL_ACTION"
    }
}
