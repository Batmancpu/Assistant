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
            if (it.outcome == HandsFreeTrial.Outcome.TIMER_STARTED)
                it.timerId?.let { id -> timerContext.select(id, android.os.SystemClock.elapsedRealtime()) }
        }
        return try {
            when (val command = task.native()) {
                NativeCommand.TimerQuery -> DirectLocalActions.Result(HandsFreeTrial.Outcome.CONTROL_UPDATED, TimerStore(c).summary())
                is NativeCommand.TimerEdit -> {
                    val store = TimerStore(c)
                    val now = store.clock()
                    val active = store.read().filter { it.paused || it.remaining(now) > 0L }
                    val selected = timerContext.resolve(now.elapsed)?.takeIf { id -> active.any { it.id == id } }
                        ?: active.singleOrNull()?.id
                        ?: return DirectLocalActions.Result(HandsFreeTrial.Outcome.ACTION_REJECTED, "Choose a timer in Friday first")
                    val mutation = store.change(selected, command.action, command.seconds * 1000L)
                    if (mutation.state != TimerMutationState.UPDATED) {
                        if (mutation.state == TimerMutationState.UNCERTAIN) timerContext.clear()
                        DirectLocalActions.Result(
                            if (mutation.state == TimerMutationState.UNCERTAIN) HandsFreeTrial.Outcome.ACTION_UNCERTAIN else HandsFreeTrial.Outcome.ACTION_REJECTED,
                            mutation.detail)
                    } else {
                        if (command.action == TimerChange.CANCEL) timerContext.clear() else timerContext.select(selected, now.elapsed)
                        DirectLocalActions.Result(HandsFreeTrial.Outcome.TIMER_UPDATED)
                    }
                }
                is NativeCommand.Device -> {
                    val target = hardware ?: HardwareActions(c.applicationContext).also { hardware = it }
                    val receipt = target.request(command)
                    val outcome = when (receipt.state) {
                        DeviceActionState.VERIFIED -> HandsFreeTrial.Outcome.CONTROL_UPDATED
                        DeviceActionState.REQUESTED -> HandsFreeTrial.Outcome.CONTROL_REQUESTED
                        DeviceActionState.REJECTED, DeviceActionState.UNAVAILABLE -> HandsFreeTrial.Outcome.ACTION_REJECTED
                        DeviceActionState.UNCERTAIN -> HandsFreeTrial.Outcome.ACTION_UNCERTAIN
                    }
                    DirectLocalActions.Result(outcome, receipt.detail)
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
