package com.mangoloads.siri

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.PowerManager

/** Main-process native local execution only. Handoffs require visible review. */
internal object WakeBackgroundExecutor {
    private val timerContext = TimerContext()
    private var hardware: HardwareActions? = null
    fun clear() { timerContext.clear(); hardware?.clearContext() }

    fun allowed(c: Context) = WakeLifecycle.awake(c) && FridayPower(c).enabled &&
        c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
        c.getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_NORMAL &&
        (c.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: Int.MAX_VALUE) < PowerManager.THERMAL_STATUS_SEVERE

    fun execute(c: Context, task: WakeBackgroundTask): DirectLocalActions.Result {
        if (!allowed(c)) return DirectLocalActions.Result(HandsFreeTrial.Outcome.ACTION_REJECTED)
        val legacy = task.legacy()
        if (legacy != null) return DirectLocalActions.execute(c, legacy).also {
            it.timerId?.let { id -> timerContext.select(id, android.os.SystemClock.elapsedRealtime()) }
        }
        return try {
            when (val command = task.native()) {
                is NativeCommand.TimerEdit -> {
                    val store = TimerStore(c)
                    val now = store.clock()
                    val active = store.read().filter { it.paused || it.remaining(now) > 0L }
                    val selected = timerContext.resolve(now.elapsed)?.takeIf { id -> active.any { it.id == id } }
                        ?: active.singleOrNull()?.id
                        ?: return DirectLocalActions.Result(HandsFreeTrial.Outcome.ACTION_REJECTED, "Choose a timer in Friday first")
                    if (!store.change(selected, command.action, command.seconds * 1000L))
                        DirectLocalActions.Result(HandsFreeTrial.Outcome.ACTION_REJECTED, "Timer change unavailable")
                    else {
                        if (command.action == TimerChange.CANCEL) timerContext.clear() else timerContext.select(selected, now.elapsed)
                        DirectLocalActions.Result(HandsFreeTrial.Outcome.TIMER_UPDATED)
                    }
                }
                is NativeCommand.Device -> {
                    val target = hardware ?: HardwareActions(c.applicationContext).also { hardware = it }
                    val result = target.request(command)
                    val outcome = when {
                        result == "Setting updated" || result == "Ringer mode updated" || result.startsWith("Media volume ") &&
                            result.matches(Regex("Media volume [0-9]+ of [0-9]+")) -> HandsFreeTrial.Outcome.CONTROL_UPDATED
                        result == "Flashlight change requested" || result == "Media request handed off" -> HandsFreeTrial.Outcome.CONTROL_REQUESTED
                        else -> HandsFreeTrial.Outcome.ACTION_REJECTED
                    }
                    DirectLocalActions.Result(outcome, result)
                }
                is NativeCommand.Calculation -> DirectLocalActions.Result(HandsFreeTrial.Outcome.CALCULATED, command.result)
                else -> DirectLocalActions.Result(HandsFreeTrial.Outcome.ACTION_REJECTED)
            }
        } catch (e: Exception) {
            FridayTrace.exception(c, TraceSource.ACTION, e, 2L)
            DirectLocalActions.Result(HandsFreeTrial.Outcome.ACTION_UNCERTAIN)
        }
    }
}
