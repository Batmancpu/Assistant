package com.mangoloads.siri

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import java.util.UUID

/** Main-process, non-exported execution boundary. No raw speech crosses processes. */
internal object HandsFreeTrial {
    private const val PREFS = "friday-hands-free-trial"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun begin(context: Context): String? {
        WakeCommandReview.clear(context)
        val token = UUID.randomUUID().toString()
        if (!prefs(context).edit().putString("session", token).putLong("last-issue", 0).remove("outcome").remove("manual-resume").commit()) return null
        if (!WakeRuntimePermit.write(context, token)) { revoke(context); return null }
        return token
    }

    fun revoke(context: Context) {
        WakeCommandReview.clear(context)
        WakeBackgroundExecutor.clear()
        WakeRuntimePermit.clear(context)
        prefs(context).edit().remove("session").remove("last-issue").remove("manual-resume").commit()
    }

    /** Revoke old wake action authority before yielding the recorder. A resume permit is one-shot. */
    fun pauseForManual(context: Context, wasRunning: Boolean): String? {
        WakeCommandReview.clear(context)
        WakeRuntimePermit.clear(context)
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

    fun sessionCurrent(context: Context, session: String?): Boolean =
        session != null && prefs(context).getString("session", null) == session && FridayPower(context).enabled && WakeRuntimePermit.valid(context, session)

    fun consume(context: Context, session: String?, issued: Long): Boolean {
        val p = prefs(context)
        val blocked = when {
            session == null || p.getString("session", null) != session || !WakeRuntimePermit.valid(context, session) -> 1L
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
        ACTION_REJECTED("Trial action rejected"), ACTION_UNCERTAIN("Action outcome unverified"),
        REVIEW_REQUIRED("Command ready for review"), REVIEW_UNAVAILABLE("Command review unavailable"),
        TIMER_UPDATED("Timer updated"), CONTROL_UPDATED("Control updated"), CONTROL_REQUESTED("Control request submitted"),
        CALCULATED("Calculation complete"), CANCELLED("Cancelled")
    }

    fun report(context: Context, outcome: Outcome, notify: Boolean = true, detail: String? = null) {
        prefs(context).edit().putString("outcome", outcome.name).apply()
        if (!notify) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled() || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            val channel = "friday-trial-result"
            manager.createNotificationChannel(NotificationChannel(channel, "Friday action results", NotificationManager.IMPORTANCE_LOW))
            manager.notify(92, Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_friday_notification)
                .setContentTitle(outcome.label)
                .setContentText(detail?.take(120))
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

/** Main-process, ephemeral, one-use command review; only bounded typed commands are retained. */
internal object WakeCommandReview {
    private const val ID = 93
    private const val CHANNEL = "friday-command-review"
    data class Review(val nonce: String, val session: String, val issued: Long, val command: WakeBackgroundTask)
    private var pending: Review? = null

    fun clear(context: Context) {
        pending = null
        try { context.getSystemService(NotificationManager::class.java)?.cancel(ID) } catch (_: RuntimeException) {}
    }

    fun offer(context: Context, command: WakeBackgroundTask, session: String): Boolean {
        clear(context)
        if (command.native() == null || !HandsFreeTrial.sessionCurrent(context, session) || !WakeLifecycle.awake(context)) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!nm.areNotificationsEnabled() || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Friday command review", NotificationManager.IMPORTANCE_HIGH))
            if (nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
            val review = Review(UUID.randomUUID().toString(), session, SystemClock.elapsedRealtime(), command)
            val flags = PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
            val approve = if (command.needsActivity()) PendingIntent.getActivity(context, ID,
                Intent(context, WakeReviewActivity::class.java).putExtra("nonce", review.nonce), flags)
            else PendingIntent.getBroadcast(context, ID,
                Intent(context, WakeActionReceiver::class.java).setAction(WakeActionReceiver.CONFIRM).putExtra("nonce", review.nonce), flags)
            val action = Notification.Action.Builder(null, if (command.needsActivity()) "Review command" else "Run command", approve)
                .setAuthenticationRequired(true).build()
            pending = review
            nm.notify(ID, Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_friday_notification).setContentTitle("Friday · Confirm command")
                .setContentText(command.reviewLabel()).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setTimeoutAfter(20_000L).setAutoCancel(true).addAction(action)
                .build())
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (pending?.nonce == review.nonce) clear(context.applicationContext)
            }, 20_000L)
            true
        } catch (_: RuntimeException) { clear(context); false }
    }

    fun take(context: Context, nonce: String?): Review? {
        val review = pending ?: return null
        if (nonce == null || nonce != review.nonce) return null
        clear(context)
        if (!WakeDispatchPolicy.reviewFresh(review.issued, SystemClock.elapsedRealtime()) ||
            !HandsFreeTrial.sessionCurrent(context, review.session)) return null
        return review.takeIf { it.command.native() != null && WakeLifecycle.awake(context) }
    }
}

class WakeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == CONFIRM) {
            val review = WakeCommandReview.take(context, intent.getStringExtra("nonce")) ?: return
            if (review.command.needsActivity()) return
            val result = WakeBackgroundExecutor.execute(context, review.command)
            HandsFreeTrial.report(context, result.outcome, detail = result.detail)
            return
        }
        if (intent.action != ACTION) return
        val command = WakeBackgroundTask(intent.getStringExtra("kind").orEmpty(), intent.getIntExtra("value", -1), intent.getStringExtra("argument").orEmpty())
        val origin = WakeCommandOrigin.entries.firstOrNull { it.name == intent.getStringExtra("origin") } ?: return
        val session = intent.getStringExtra("session") ?: return
        val accepted = command.native() != null && HandsFreeTrial.consume(context, session, intent.getLongExtra("issued", -1L))
        FridayTrace.event(context, TraceSource.ACTION, TraceEvent.ACTION_AUTH, accepted.bit())
        if (!accepted) return
        WakeCommandReview.clear(context)
        val prefs = context.getSharedPreferences("friday-controls", Context.MODE_PRIVATE)
        if (command.native() is NativeCommand.Cancel) {
            HandsFreeTrial.report(context, HandsFreeTrial.Outcome.CANCELLED)
            return
        }
        val mediaActive = context.getSystemService(AudioManager::class.java)?.isMusicActive ?: true
        val automatic = WakeDispatchPolicy.automaticAuthorityAllowed(mediaActive) && command.automatic(origin,
            prefs.getBoolean("direct-local-timers", true), prefs.getBoolean("personal-wake-direct", false),
            prefs.getBoolean("expanded-wake-direct", false))
        val result = if (automatic) WakeBackgroundExecutor.execute(context, command)
            else if (WakeCommandReview.offer(context, command, session)) DirectLocalActions.Result(HandsFreeTrial.Outcome.REVIEW_REQUIRED)
            else DirectLocalActions.Result(HandsFreeTrial.Outcome.REVIEW_UNAVAILABLE)
        HandsFreeTrial.report(context, result.outcome, notify = result.outcome != HandsFreeTrial.Outcome.REVIEW_REQUIRED, detail = result.detail)
    }
    companion object {
        internal const val ACTION = "com.mangoloads.siri.WAKE_TRIAL_ACTION"
        internal const val CONFIRM = "com.mangoloads.siri.CONFIRM_WAKE_COMMAND"
    }
}
