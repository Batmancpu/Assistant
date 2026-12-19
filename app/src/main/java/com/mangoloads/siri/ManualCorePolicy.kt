package com.mangoloads.siri

/** Foreground-only allowlist. Background dispatch has its own stricter policy. */
internal object ManualCorePolicy {
    fun eligible(command: NativeCommand): Boolean = when (command) {
        is NativeCommand.Timer -> command.seconds in 1..3600
        NativeCommand.TimerQuery -> true
        is NativeCommand.TimerEdit -> command.action == TimerChange.CANCEL && command.seconds == 0
        is NativeCommand.Launch -> command.app.matches(Regex("[a-z0-9]+(?: [a-z0-9]+){0,4}"))
        is NativeCommand.OpenSettings -> true
        is NativeCommand.Device -> when (command.control) {
            DeviceControl.BRIGHTNESS -> command.amount in 10..100
            DeviceControl.VOLUME_SET -> command.amount in 0..100
            DeviceControl.BRIGHTNESS_UP, DeviceControl.BRIGHTNESS_DOWN,
            DeviceControl.VOLUME_UP, DeviceControl.VOLUME_DOWN -> command.amount in 0..100
            DeviceControl.MEDIA_PLAY, DeviceControl.MEDIA_PAUSE, DeviceControl.MEDIA_TOGGLE,
            DeviceControl.MEDIA_NEXT, DeviceControl.MEDIA_PREVIOUS, DeviceControl.VOLUME_MUTE,
            DeviceControl.VOLUME_UNMUTE, DeviceControl.TORCH_ON, DeviceControl.TORCH_OFF -> command.amount == 0
            else -> false
        }
        else -> false
    }
}
