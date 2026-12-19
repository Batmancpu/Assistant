package com.mangoloads.siri

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException

internal class TimerStore(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "timers-v1.bin"))

    fun clock() = TimerClock(SystemClock.elapsedRealtime(), System.currentTimeMillis(),
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1))

    fun read(): List<FridayTimer> = synchronized(lock) { load() }

    /** A read-only snapshot. No scheduling or mutation occurs during a query. */
    fun summary(): String = synchronized(lock) {
        val now = clock()
        val active = load().filter { it.paused || it.remaining(now) > 0 }
        if (active.isEmpty()) "No active timers" else active.joinToString(" · ") {
            val seconds = (it.remaining(now) + 999) / 1000
            "$seconds seconds" + if (it.paused) " paused" else " left"
        }
    }

    fun create(id: String, millis: Long): TimerMutationReceipt =
        edit("Timer started", id) { TimerLedger.create(it, id, millis, clock()) }

    fun change(id: String, action: TimerChange, amount: Long): TimerMutationReceipt =
        edit("Timer updated", id) { TimerLedger.change(it, id, action, amount, clock()) }

    private fun edit(label: String, id: String, transform: (List<FridayTimer>) -> List<FridayTimer>?): TimerMutationReceipt = synchronized(lock) {
        val existing = try { load() } catch (_: Exception) {
            return TimerMutationReceipt(TimerMutationState.UNCERTAIN, "Stored timer state is unreadable; inspect timers before retrying")
        }
        val next = transform(existing) ?: return TimerMutationReceipt(TimerMutationState.REJECTED, "Timer change was not applied")
        try { save(next) } catch (_: Exception) {
            return TimerMutationReceipt(TimerMutationState.UNCERTAIN, "Timer save could not be verified; check timers before retrying")
        }
        try {
            schedule(next)
            TimerMutationReceipt(TimerMutationState.UPDATED, label, id)
        } catch (_: Exception) {
            TimerMutationReceipt(TimerMutationState.UNCERTAIN, "Timer was stored, but alert scheduling is uncertain; check timers before retrying", id)
        }
    }

    fun reconcile() = synchronized(lock) {
        val timers = load()
        val now = clock()
        val expired = timers.filter { !it.paused && it.remaining(now) == 0L }
        val active = timers - expired.toSet()
        if (expired.isNotEmpty()) {
            if (try { notifyElapsed(expired.size) } catch (e: Exception) { FridayTrace.exception(context, TraceSource.ACTION, e, 3L); false }) save(active)
            else { schedule(active); return@synchronized }
        }
        schedule(active)
    }

    private fun load(): List<FridayTimer> {
        val stream = try { file.openRead() } catch (_: FileNotFoundException) {
            check(!file.baseFile.exists())
            return emptyList()
        }
        return DataInputStream(stream).use { input ->
            check(input.readInt() == SCHEMA)
            val count = input.readInt()
            check(count in 0..TimerLedger.MAX_TIMERS)
            List(count) {
                val timer = FridayTimer(input.readUTF(), input.readLong(), input.readLong(), input.readInt(), input.readLong())
                check(timer.id.length == 36 && timer.pausedMillis in 0..TimerLedger.MAX_MILLIS)
                timer
            }.also { timers ->
                check(timers.map { it.id }.distinct().size == count && input.read() == -1)
            }
        }
    }

    private fun save(timers: List<FridayTimer>) {
        val stream = file.startWrite()
        try {
            val output = DataOutputStream(stream)
            output.writeInt(SCHEMA)
            output.writeInt(timers.size)
            for (timer in timers) {
                output.writeUTF(timer.id)
                output.writeLong(timer.deadlineElapsed)
                output.writeLong(timer.deadlineWall)
                output.writeInt(timer.boot)
                output.writeLong(timer.pausedMillis)
            }
            output.flush()
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }

    private fun schedule(timers: List<FridayTimer>) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: error("Alarm service unavailable")
        val alarm = PendingIntent.getBroadcast(context, 30, Intent(context, FridayTimerReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val now = clock()
        val next = timers.filterNot { it.paused }.minOfOrNull { it.remaining(now) }
        if (next == null) manager.cancel(alarm)
        else {
            val deadline = now.elapsed + next
            if (manager.canScheduleExactAlarms()) {
                try {
                    manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, alarm)
                    return
                } catch (_: SecurityException) {
                    // Exact access can be revoked between the check and the request.
                }
            }
            manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, alarm)
        }
    }

    private fun notifyElapsed(count: Int): Boolean {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Friday timers", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(context, 31, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(32, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_friday_notification)
            .setContentTitle(if (count == 1) "Friday timer finished" else "$count Friday timers finished")
            .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).build())
        return true
    }

    companion object {
        private const val SCHEMA = 1
        private const val CHANNEL = "friday-timers"
        private val lock = Any()
    }
}

class FridayTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        Thread({
            try { TimerStore(context).reconcile() } catch (e: Exception) { FridayTrace.exception(context, TraceSource.ACTION, e, 3L) }
            finally { pending.finish() }
        }, "friday-timer-reconcile").start()
    }
}
