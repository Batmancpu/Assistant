package com.mangoloads.siri

import android.content.Context
import android.content.ComponentName
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.os.SystemClock
import android.service.notification.NotificationListenerService

enum class DeviceControl(val label: String) {
    MEDIA_TOGGLE("Toggle media"), MEDIA_PLAY("Resume media"), MEDIA_PAUSE("Pause media"), MEDIA_NEXT("Next track"), MEDIA_PREVIOUS("Previous track"),
    VOLUME_SET("Set media volume"), VOLUME_MUTE("Mute media"), VOLUME_UNMUTE("Unmute media"),
    VOLUME_UP("Raise media volume"), VOLUME_DOWN("Lower media volume"), LOUDER("Raise selected audio"), QUIETER("Lower selected audio"), BRIGHTNESS("Set brightness"),
    BRIGHTNESS_UP("Increase brightness"), BRIGHTNESS_DOWN("Decrease brightness"),
    TORCH_ON("Turn on flashlight"), TORCH_OFF("Turn off flashlight"),
    ROTATION_ON("Enable auto-rotate"), ROTATION_OFF("Disable auto-rotate"),
    RINGER_NORMAL("Set normal ringer"), RINGER_VIBRATE("Set vibrate ringer")
}

/** Android notification access is optional. This service does not inspect notification data. */
class FridayMediaSessionAccess : NotificationListenerService()

internal class HardwareActions(private val activity: Context) {
    private var volumeContextUntil = 0L
    fun clearContext() { volumeContextUntil = 0L }

    fun request(command: NativeCommand.Device): DeviceActionReceipt = try {
        when (command.control) {
            DeviceControl.MEDIA_TOGGLE, DeviceControl.MEDIA_PLAY, DeviceControl.MEDIA_PAUSE, DeviceControl.MEDIA_NEXT,
            DeviceControl.MEDIA_PREVIOUS -> media(command.control)
            DeviceControl.VOLUME_SET -> setVolume(command.amount)
            DeviceControl.VOLUME_MUTE, DeviceControl.VOLUME_UNMUTE -> mute(command.control == DeviceControl.VOLUME_MUTE)
            DeviceControl.VOLUME_UP, DeviceControl.VOLUME_DOWN -> volume(command.control, command.amount)
            DeviceControl.LOUDER, DeviceControl.QUIETER -> {
                if (SystemClock.elapsedRealtime() >= volumeContextUntil) unavailable("No recent Friday volume change")
                else volume(if (command.control == DeviceControl.LOUDER) DeviceControl.VOLUME_UP else DeviceControl.VOLUME_DOWN)
            }
            DeviceControl.BRIGHTNESS -> brightness(command.amount)
            DeviceControl.BRIGHTNESS_UP -> relativeBrightness(command.amount.takeIf { it > 0 } ?: 10)
            DeviceControl.BRIGHTNESS_DOWN -> relativeBrightness(-(command.amount.takeIf { it > 0 } ?: 10))
            DeviceControl.TORCH_ON, DeviceControl.TORCH_OFF -> torch(command.control == DeviceControl.TORCH_ON)
            DeviceControl.ROTATION_ON, DeviceControl.ROTATION_OFF -> setting(
                Settings.System.ACCELEROMETER_ROTATION, if (command.control == DeviceControl.ROTATION_ON) 1 else 0)
            DeviceControl.RINGER_NORMAL, DeviceControl.RINGER_VIBRATE -> ringer(command.control == DeviceControl.RINGER_VIBRATE)
        }
    } catch (_: SecurityException) {
        rejected("Android denied this control")
    } catch (_: Exception) {
        unavailable("This control is unavailable")
    }

    private fun audio() = activity.getSystemService(AudioManager::class.java) ?: error("No audio manager")

    private fun setVolume(percent: Int): DeviceActionReceipt {
        if (percent !in 0..100) return rejected("Volume must be 0 to 100 percent")
        val audio = audio()
        if (audio.isVolumeFixed || audio.mode != AudioManager.MODE_NORMAL) return unavailable("Media volume unavailable")
        val stream = AudioManager.STREAM_MUSIC
        val minimum = audio.getStreamMinVolume(stream)
        val maximum = audio.getStreamMaxVolume(stream)
        val target = minimum + ((maximum - minimum) * percent + 50) / 100
        if (target > maxOf(minimum, maximum * 7 / 10)) return rejected("Requested volume exceeds Friday's limit")
        audio.setStreamVolume(stream, target, 0)
        if (audio.getStreamVolume(stream) != target) return uncertain("Media volume request unverified")
        volumeContextUntil = SystemClock.elapsedRealtime() + 90_000L
        return verified("Media volume $target of $maximum", target)
    }

    private fun mute(muted: Boolean): DeviceActionReceipt {
        val audio = audio()
        if (audio.isVolumeFixed || audio.mode != AudioManager.MODE_NORMAL) return unavailable("Media volume unavailable")
        val stream = AudioManager.STREAM_MUSIC
        audio.adjustStreamVolume(stream, if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
        return if (audio.isStreamMute(stream) == muted) verified(if (muted) "Media muted" else "Media unmuted")
            else uncertain("Media mute request unverified")
    }

    private fun volume(control: DeviceControl, percent: Int = 0): DeviceActionReceipt {
        val audio = audio()
        if (audio.isVolumeFixed || audio.mode != AudioManager.MODE_NORMAL) return unavailable("Media volume unavailable")
        val stream = AudioManager.STREAM_MUSIC
        val current = audio.getStreamVolume(stream)
        val minimum = audio.getStreamMinVolume(stream)
        val maximum = audio.getStreamMaxVolume(stream)
        val safeUpper = maxOf(minimum, maximum * 7 / 10)
        val step = maxOf(1, ((maximum - minimum) * percent + 50) / 100)
        val next = if (control == DeviceControl.VOLUME_UP) {
            if (current >= safeUpper) return rejected("Media volume is already at Friday's limit")
            minOf(safeUpper, current + step)
        } else {
            if (current <= minimum) return rejected("Media volume is already at minimum")
            maxOf(minimum, current - step)
        }
        audio.setStreamVolume(stream, next, 0)
        if (audio.getStreamVolume(stream) != next) return uncertain("Media volume request unverified")
        volumeContextUntil = SystemClock.elapsedRealtime() + 90_000L
        return verified("Media volume $next of $maximum", next)
    }

    private fun relativeBrightness(delta: Int): DeviceActionReceipt {
        if (!Settings.System.canWrite(activity)) return rejected("Allow Modify system settings before changing brightness")
        val resolver = activity.contentResolver
        if (Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, -1) != Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            return rejected("Android is managing brightness. Turn off adaptive brightness to use this control.")
        val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        if (current !in 0..255) return unavailable("Current brightness unavailable")
        val currentPercent = (current * 100 + 127) / 255
        if ((delta < 0 && currentPercent <= 10) || (delta > 0 && currentPercent >= 100))
            return rejected("Brightness already at Friday's limit")
        val percent = (currentPercent + delta).coerceIn(10, 100)
        val target = percent * 255 / 100
        if (target == current) return rejected("Brightness already at Friday's limit")
        return brightness(percent)
    }

    private fun brightness(percent: Int): DeviceActionReceipt {
        if (percent !in 10..100) return rejected("Brightness must be 10 to 100 percent")
        if (!Settings.System.canWrite(activity)) return rejected("Allow Modify system settings before changing brightness")
        val resolver = activity.contentResolver
        if (Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, -1) != Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
            return rejected("Android is managing brightness")
        }
        return setting(Settings.System.SCREEN_BRIGHTNESS, percent * 255 / 100)
    }

    private fun setting(key: String, value: Int): DeviceActionReceipt {
        if (!Settings.System.canWrite(activity)) return rejected("Allow Modify system settings for this control")
        val resolver = activity.contentResolver
        val confirmed = Settings.System.putInt(resolver, key, value) && Settings.System.getInt(resolver, key, -1) == value
        return if (confirmed) verified("Setting updated", value) else uncertain("Android did not confirm the setting")
    }

    private fun torch(on: Boolean): DeviceActionReceipt {
        val manager = activity.getSystemService(CameraManager::class.java) ?: return unavailable("No flashlight available")
        val camera = manager.cameraIdList.filter { id ->
            val attributes = manager.getCameraCharacteristics(id)
            attributes.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                attributes.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }.singleOrNull() ?: return unavailable("Rear flashlight unavailable or ambiguous")
        manager.setTorchMode(camera, on)
        return requested("Flashlight change requested")
    }

    private fun ringer(vibrate: Boolean): DeviceActionReceipt {
        val audio = audio()
        if (audio.mode != AudioManager.MODE_NORMAL) return rejected("Ringer unavailable during a call")
        val mode = if (vibrate) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
        audio.ringerMode = mode
        return if (audio.ringerMode == mode) verified("Ringer mode updated", mode) else uncertain("Android did not confirm the ringer mode")
    }

    private fun media(control: DeviceControl): DeviceActionReceipt {
        val manager = activity.getSystemService(MediaSessionManager::class.java) ?: return unavailable("Media sessions unavailable")
        val listener = ComponentName(activity, FridayMediaSessionAccess::class.java)
        val action = when (control) {
            DeviceControl.MEDIA_TOGGLE -> 0L
            DeviceControl.MEDIA_PLAY -> PlaybackState.ACTION_PLAY
            DeviceControl.MEDIA_PAUSE -> PlaybackState.ACTION_PAUSE
            DeviceControl.MEDIA_NEXT -> PlaybackState.ACTION_SKIP_TO_NEXT
            DeviceControl.MEDIA_PREVIOUS -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            else -> return rejected("Unsupported media control")
        }
        val eligible = manager.getActiveSessions(listener).filter { controller ->
            val state = controller.playbackState ?: return@filter false
            if (control == DeviceControl.MEDIA_TOGGLE) {
                (state.state == PlaybackState.STATE_PLAYING && state.actions and PlaybackState.ACTION_PAUSE != 0L) ||
                    (state.state == PlaybackState.STATE_PAUSED && state.actions and PlaybackState.ACTION_PLAY != 0L)
            } else state.actions and action != 0L && when (control) {
                DeviceControl.MEDIA_PLAY -> state.state in listOf(PlaybackState.STATE_PAUSED, PlaybackState.STATE_STOPPED)
                else -> state.state == PlaybackState.STATE_PLAYING
            }
        }
        val single = eligible.singleOrNull() ?: return unavailable("No single eligible media session")
        when (control) {
            DeviceControl.MEDIA_TOGGLE -> when (single.playbackState?.state) {
                PlaybackState.STATE_PLAYING -> single.transportControls.pause()
                PlaybackState.STATE_PAUSED -> single.transportControls.play()
                else -> return unavailable("Media state changed")
            }
            DeviceControl.MEDIA_PLAY -> single.transportControls.play()
            DeviceControl.MEDIA_PAUSE -> single.transportControls.pause()
            DeviceControl.MEDIA_NEXT -> single.transportControls.skipToNext()
            DeviceControl.MEDIA_PREVIOUS -> single.transportControls.skipToPrevious()
            else -> return rejected("Unsupported media control")
        }
        return requested("Media request handed off")
    }

    private fun verified(detail: String, value: Int? = null) = DeviceActionReceipt(DeviceActionState.VERIFIED, detail, value)
    private fun requested(detail: String) = DeviceActionReceipt(DeviceActionState.REQUESTED, detail)
    private fun rejected(detail: String) = DeviceActionReceipt(DeviceActionState.REJECTED, detail)
    private fun unavailable(detail: String) = DeviceActionReceipt(DeviceActionState.UNAVAILABLE, detail)
    private fun uncertain(detail: String) = DeviceActionReceipt(DeviceActionState.UNCERTAIN, detail)
}
