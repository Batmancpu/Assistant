package com.mangoloads.siri

/** Structured, bounded task arguments only; never a raw transcript or executable intent. */
internal data class WakeBackgroundTask(val kind: String, val value: Int, val argument: String = "") {
    fun legacy(): WakeTrialCommand? = WakeTrialCommand(kind, value).takeIf { argument.isEmpty() && it.valid() }
    fun native(): NativeCommand? {
        legacy()?.let {
            return when (kind) {
                "timer" -> NativeCommand.Timer(value)
                "brightness" -> NativeCommand.Device(DeviceControl.BRIGHTNESS, value)
                "brightness_up" -> NativeCommand.Device(DeviceControl.BRIGHTNESS_UP)
                "brightness_down" -> NativeCommand.Device(DeviceControl.BRIGHTNESS_DOWN)
                else -> null
            }
        }
        if (argument.length > 80) return null
        return when (kind) {
            "relative" -> DeviceControl.entries.firstOrNull { it.name == argument && it in setOf(
                DeviceControl.VOLUME_UP, DeviceControl.VOLUME_DOWN, DeviceControl.BRIGHTNESS_UP, DeviceControl.BRIGHTNESS_DOWN
            ) && value in 1..100 }?.let { NativeCommand.Device(it, value) }
            "timer_query" -> if (value == 0 && argument.isEmpty()) NativeCommand.TimerQuery else null
            "volume_set" -> if (argument.isEmpty() && value in 0..100) NativeCommand.Device(DeviceControl.VOLUME_SET, value) else null
            "device" -> DeviceControl.entries.firstOrNull { it.name == argument && it !in setOf(
                DeviceControl.BRIGHTNESS, DeviceControl.BRIGHTNESS_UP, DeviceControl.BRIGHTNESS_DOWN, DeviceControl.VOLUME_SET
            ) }?.takeIf { value == 0 }?.let { NativeCommand.Device(it) }
            "timer_edit" -> TimerChange.entries.firstOrNull { it.name == argument }?.takeIf {
                if (it in setOf(TimerChange.PAUSE, TimerChange.RESUME, TimerChange.CANCEL)) value == 0 else value in 1..3600
            }?.let { NativeCommand.TimerEdit(it, value) }
            "launch" -> if (value == 0 && argument.matches(Regex("[a-z0-9]+(?: [a-z0-9]+){0,4}")))
                (NativeCommandParser.parse("open $argument") as? NativeCommand.Launch)?.takeIf { it.app == argument } else null
            "settings" -> SettingsPage.entries.firstOrNull { it.name == argument && value == 0 }?.let { NativeCommand.OpenSettings(it) }
            "alarm" -> if (argument.isEmpty() && value in 0..1439) NativeCommand.Alarm(value / 60, value % 60) else null
            "reminder" -> if (value in 0..2879 && argument.matches(Regex("[a-z0-9][a-z0-9 .'-]{0,79}")))
                NativeCommand.ReminderDraft(value >= 1440, value % 1440 / 60, value % 60, argument) else null
            "communication" -> CommunicationChannel.entries.firstOrNull { it.name == argument && value == 0 }?.let { NativeCommand.Communication(it) }
            "calculation" -> if (value == 0 && argument.matches(Regex("[-+0-9.]+(?: [a-z]+)?"))) NativeCommand.Calculation("", argument) else null
            "cancel" -> if (value == 0 && argument.isEmpty()) NativeCommand.Cancel else null
            else -> null
        }
    }
    fun needsActivity() = kind in setOf("launch", "settings", "alarm", "reminder", "communication")
    fun reviewLabel(): String = legacy()?.reviewLabel() ?: when (val command = native()) {
        is NativeCommand.Calculation -> "Result: ${command.result}"
        is NativeCommand.TimerEdit -> when (command.action) {
            TimerChange.PAUSE -> "Pause timer"; TimerChange.RESUME -> "Resume timer"; TimerChange.CANCEL -> "Cancel timer"
            TimerChange.REPLACE -> "Set timer to $value seconds"; TimerChange.ADD -> "Add $value seconds"; TimerChange.SUBTRACT -> "Subtract $value seconds"
        }
        else -> command?.label ?: "Unsupported command"
    }
    fun automatic(origin: WakeCommandOrigin, directEnabled: Boolean, personalEnabled: Boolean, expandedEnabled: Boolean): Boolean {
        if (native() == null || needsActivity() || kind == "cancel") return false
        if (legacy() != null) return WakeDispatchPolicy.automatic(origin, directEnabled, personalEnabled)
        return directEnabled && expandedEnabled && origin == WakeCommandOrigin.NATIVE_VERIFIED &&
            !(kind == "timer_edit" && argument == TimerChange.CANCEL.name)
    }

    companion object {
        fun from(command: NativeCommand): WakeBackgroundTask? {
            WakeTrialCommand.from(command)?.let { return WakeBackgroundTask(it.kind, it.value) }
            return when (command) {
                is NativeCommand.Device -> if (command.control == DeviceControl.VOLUME_SET)
                    WakeBackgroundTask("volume_set", command.amount) else WakeBackgroundTask(if (command.amount == 0) "device" else "relative", command.amount, command.control.name)
                NativeCommand.TimerQuery -> WakeBackgroundTask("timer_query", 0)
                is NativeCommand.TimerEdit -> WakeBackgroundTask("timer_edit", command.seconds, command.action.name)
                is NativeCommand.Launch -> WakeBackgroundTask("launch", 0, command.app)
                is NativeCommand.OpenSettings -> WakeBackgroundTask("settings", 0, command.destination.name)
                is NativeCommand.Alarm -> WakeBackgroundTask("alarm", command.hour * 60 + command.minute)
                is NativeCommand.ReminderDraft -> WakeBackgroundTask("reminder", (if (command.tomorrow) 1440 else 0) + command.hour * 60 + command.minute, command.text)
                is NativeCommand.Communication -> WakeBackgroundTask("communication", 0, command.channel.name)
                is NativeCommand.Calculation -> WakeBackgroundTask("calculation", 0, command.result)
                NativeCommand.Cancel -> WakeBackgroundTask("cancel", 0)
                is NativeCommand.Timer -> null
            }?.takeIf { it.native() != null }
        }
    }
}
