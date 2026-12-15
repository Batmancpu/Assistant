package com.mangoloads.siri

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.NotificationChannel
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.media.AudioManager
import java.util.UUID

/** Shared native executor for the restricted timer/brightness allowlist.
 * Callers must first consume their own fresh, one-use recognition authorization. */
internal object DirectLocalActions {
    data class Result(val outcome: HandsFreeTrial.Outcome, val detail: String = outcome.label, val timerId: String? = null)

    fun execute(context: Context, command: WakeTrialCommand): Result {
        val result = executeInternal(context, command)
        FridayTrace.event(context, TraceSource.ACTION, TraceEvent.ACTION_RESULT, result.outcome.ordinal.toLong())
        return result
    }
    private fun executeInternal(context: Context, command: WakeTrialCommand): Result {
        if (!command.valid()) return Result(HandsFreeTrial.Outcome.ACTION_REJECTED)
        return try {
            val lock = context.getSystemService(KeyguardManager::class.java)
            if (!FridayPower(context).enabled || lock == null || lock.isKeyguardLocked || lock.isDeviceLocked ||
                context.getSystemService(PowerManager::class.java)?.isInteractive != true ||
                (context.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: Int.MAX_VALUE) >= PowerManager.THERMAL_STATUS_SEVERE ||
                context.getSystemService(AudioManager::class.java)?.mode != AudioManager.MODE_NORMAL ||
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                return Result(HandsFreeTrial.Outcome.ACTION_REJECTED)
            if (command.kind == "timer") {
                val manager = context.getSystemService(NotificationManager::class.java)
                val alarm = context.getSystemService(AlarmManager::class.java)
                if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
                    manager == null || !manager.areNotificationsEnabled() || alarm?.canScheduleExactAlarms() != true) {
                    return Result(HandsFreeTrial.Outcome.TIMER_UNAVAILABLE)
                }
                manager.createNotificationChannel(NotificationChannel("friday-timers", "Friday timers", NotificationManager.IMPORTANCE_DEFAULT))
                if (manager.getNotificationChannel("friday-timers")?.importance == NotificationManager.IMPORTANCE_NONE)
                    return Result(HandsFreeTrial.Outcome.TIMER_UNAVAILABLE, "Friday timer alerts are disabled")
                val id = UUID.randomUUID().toString()
                val timer = TimerStore(context).create(id, command.value * 1000L)
                if (timer.state != TimerMutationState.UPDATED) return Result(
                    if (timer.state == TimerMutationState.UNCERTAIN) HandsFreeTrial.Outcome.ACTION_UNCERTAIN else HandsFreeTrial.Outcome.TIMER_UNAVAILABLE,
                    timer.detail, timer.timerId)
                if (!alarm.canScheduleExactAlarms())
                    return Result(HandsFreeTrial.Outcome.ACTION_UNCERTAIN, "Timer stored; exact alert access changed. Check timers before retrying.", timer.timerId)
                Result(HandsFreeTrial.Outcome.TIMER_STARTED, timerId = timer.timerId)
            } else {
                val control = when (command.kind) {
                    "brightness_up" -> DeviceControl.BRIGHTNESS_UP
                    "brightness_down" -> DeviceControl.BRIGHTNESS_DOWN
                    else -> DeviceControl.BRIGHTNESS
                }
                val receipt = HardwareActions(context).request(NativeCommand.Device(control, command.value))
                when (receipt.state) {
                    DeviceActionState.VERIFIED -> Result(HandsFreeTrial.Outcome.SETTING_UPDATED, receipt.detail)
                    DeviceActionState.REQUESTED -> Result(HandsFreeTrial.Outcome.ACTION_UNCERTAIN, receipt.detail)
                    DeviceActionState.REJECTED, DeviceActionState.UNAVAILABLE -> Result(HandsFreeTrial.Outcome.SETTING_UNAVAILABLE, receipt.detail)
                    DeviceActionState.UNCERTAIN -> Result(HandsFreeTrial.Outcome.ACTION_UNCERTAIN, receipt.detail)
                }
            }
        } catch (e: Exception) {
            FridayTrace.exception(context, TraceSource.ACTION, e, 1L)
            // A timer may have been stored before a scheduling failure. Never retry
            // the action automatically or claim it certainly did not happen.
            Result(HandsFreeTrial.Outcome.ACTION_UNCERTAIN)
        }
    }
}
