package com.mangoloads.siri

import java.util.Locale

sealed interface NativeCommand {
    val label: String
    data class ReminderDraft(val tomorrow: Boolean, val hour: Int, val minute: Int, val text: String) : NativeCommand {
        override val label = "Review reminder"
    }
    data class Device(val control: DeviceControl, val amount: Int = 0) : NativeCommand {
        override val label = if (control == DeviceControl.VOLUME_SET) "Set media volume to $amount percent" else if (control == DeviceControl.BRIGHTNESS) "Set brightness to $amount percent" else if (amount > 0) "${control.label} by $amount percent" else control.label
    }
    data object Cancel : NativeCommand { override val label = "Cancel" }
    data class Calculation(val expression: String, val result: String) : NativeCommand {
        override val label = "$expression = $result"
    }
    data class Communication(val channel: CommunicationChannel) : NativeCommand {
        override val label = "Choose recipient · ${channel.label}"
    }
    data class Launch(val app: String) : NativeCommand { override val label = "Open $app" }
    data class OpenSettings(val destination: SettingsPage) : NativeCommand {
        override val label = "Open ${destination.label}"
    }
    data class Timer(val seconds: Int) : NativeCommand {
        override val label = "Start a ${seconds}-second timer"
    }
    data object TimerQuery : NativeCommand { override val label = "Check timers" }
    data class TimerEdit(val action: TimerChange, val seconds: Int = 0) : NativeCommand {
        override val label = "Change selected timer"
    }
    data class Alarm(val hour: Int, val minute: Int) : NativeCommand {
        override val label = "Open an alarm for %02d:%02d in Clock".format(Locale.ROOT, hour, minute)
    }
}

enum class SettingsPage(val label: String) {
    MAIN("Settings"), BATTERY("battery settings"), WIFI("Wi-Fi settings"), BLUETOOTH("Bluetooth settings"), DISPLAY("display settings")
}

internal object NativeCommandParser {
    private val units = listOf("zero", "one", "two", "three", "four", "five", "six", "seven",
        "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
        "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val timer = Regex("(?:set (?:a )?timer for|start (?:a )?timer for|timer for) ([a-z0-9 -]+) (second|minute|hour)s?")
    private val alarm = Regex("set an alarm for ([a-z0-9-]+)(?:[: ]([a-z0-9-]+))? (am|pm)")
    private val launch = Regex("(?:open|launch) ([a-z0-9]+(?: [a-z0-9]+){0,4})")
    private val reminder = Regex("remind me (today|tomorrow) at ([a-z0-9-]+)(?:[: ]([a-z0-9-]+))? (am|pm) to ([a-z0-9][a-z0-9 .'-]{0,79})")
    private val brightness = Regex("set brightness to ([a-z0-9 -]+) percent")
    private val relative = Regex("(increase|raise|decrease|lower|reduce|turn up|turn down) (?:the )?(?:media )?(volume|brightness)(?: by ([a-z0-9 -]+?)(?: percent| per cent| ?%))?")
    private val polite = Regex("^(?:(?:can|could|would) you )?(?:please )?")
    private val devices = mapOf(
        "pause" to DeviceControl.MEDIA_PAUSE, "play" to DeviceControl.MEDIA_PLAY,
        "resume" to DeviceControl.MEDIA_PLAY, "pause the movie" to DeviceControl.MEDIA_PAUSE,
        "play the movie" to DeviceControl.MEDIA_PLAY, "pause the music" to DeviceControl.MEDIA_PAUSE,
        "turn on the flashlight" to DeviceControl.TORCH_ON, "turn off the flashlight" to DeviceControl.TORCH_OFF,
        "volume up" to DeviceControl.VOLUME_UP, "volume down" to DeviceControl.VOLUME_DOWN,
        "increase brightness" to DeviceControl.BRIGHTNESS_UP, "increase the brightness" to DeviceControl.BRIGHTNESS_UP,
        "raise brightness" to DeviceControl.BRIGHTNESS_UP, "raise the brightness" to DeviceControl.BRIGHTNESS_UP,
        "decrease brightness" to DeviceControl.BRIGHTNESS_DOWN, "decrease the brightness" to DeviceControl.BRIGHTNESS_DOWN,
        "lower brightness" to DeviceControl.BRIGHTNESS_DOWN, "lower the brightness" to DeviceControl.BRIGHTNESS_DOWN,
        "make it louder" to DeviceControl.LOUDER, "make it quieter" to DeviceControl.QUIETER,
        "pause music" to DeviceControl.MEDIA_PAUSE, "pause playback" to DeviceControl.MEDIA_PAUSE,
        "resume music" to DeviceControl.MEDIA_PLAY, "play music" to DeviceControl.MEDIA_PLAY, "resume playback" to DeviceControl.MEDIA_PLAY,
        "next track" to DeviceControl.MEDIA_NEXT, "next song" to DeviceControl.MEDIA_NEXT,
        "previous track" to DeviceControl.MEDIA_PREVIOUS, "previous song" to DeviceControl.MEDIA_PREVIOUS,
        "turn on flashlight" to DeviceControl.TORCH_ON, "flashlight on" to DeviceControl.TORCH_ON,
        "turn off flashlight" to DeviceControl.TORCH_OFF, "flashlight off" to DeviceControl.TORCH_OFF,
        "turn on auto rotate" to DeviceControl.ROTATION_ON, "turn off auto rotate" to DeviceControl.ROTATION_OFF,
        "set ringer to vibrate" to DeviceControl.RINGER_VIBRATE, "set ringer to normal" to DeviceControl.RINGER_NORMAL
    )
    private val compoundWords = setOf("and", "then", "or", "not", "don't", "send", "call",
        "delete", "pay", "post", "share", "transfer", "confirm", "message")

    fun normalize(raw: String): String {
        if (raw.length > 120) return ""
        return raw.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
            .replaceFirst(polite, "").removeSuffix(" please").replaceFirst(Regex("^(?:take me to|go to) "), "open ")
    }

    fun parse(raw: String): NativeCommand? = parseNormalized(normalize(raw))

    /** Parse the already canonical text used for stability comparison and preview classification. */
    fun parseNormalized(text: String): NativeCommand? {
        if (text.length > 120 || text.isBlank()) return null
        CorePhraseGrammar.parse(text)?.let { return it }
        relative.matchEntire(text)?.let {
            val (verb, target, quantity) = it.destructured
            val amount = if (quantity.isEmpty()) 0 else number(quantity)?.takeIf { n -> n in 1..100 } ?: return null
            val up = verb in setOf("increase", "raise", "turn up")
            val control = if (target == "volume") {
                if (up) DeviceControl.VOLUME_UP else DeviceControl.VOLUME_DOWN
            } else if (up) DeviceControl.BRIGHTNESS_UP else DeviceControl.BRIGHTNESS_DOWN
            return NativeCommand.Device(control, amount)
        }
        reminder.matchEntire(text)?.let {
            val hour = number(it.groupValues[2]) ?: return null
            val spokenMinute = it.groupValues[3]
            val minute = if (spokenMinute.isEmpty()) 0 else number(spokenMinute) ?: return null
            if (hour !in 1..12 || minute !in 0..59) return null
            val clockHour = hour % 12 + if (it.groupValues[4] == "pm") 12 else 0
            return NativeCommand.ReminderDraft(it.groupValues[1] == "tomorrow", clockHour, minute, it.groupValues[5])
        }
        devices[text]?.let { return NativeCommand.Device(it) }
        brightness.matchEntire(text)?.let {
            val amount = number(it.groupValues[1]) ?: return null
            return if (amount in 10..100) NativeCommand.Device(DeviceControl.BRIGHTNESS, amount) else null
        }
        when (text) {
            "pause timer" -> return NativeCommand.TimerEdit(TimerChange.PAUSE)
            "resume timer" -> return NativeCommand.TimerEdit(TimerChange.RESUME)
            "cancel timer" -> return NativeCommand.TimerEdit(TimerChange.CANCEL)
            "cancel", "cancel that", "never mind", "stop" -> return NativeCommand.Cancel
            "prepare a call" -> return NativeCommand.Communication(CommunicationChannel.DIAL)
            "prepare a text" -> return NativeCommand.Communication(CommunicationChannel.SMS)
            "prepare a whatsapp message" -> return NativeCommand.Communication(CommunicationChannel.WHATSAPP)
            "prepare a whatsapp video call" -> return NativeCommand.Communication(CommunicationChannel.WHATSAPP_VIDEO)
            "settings", "open settings" -> return NativeCommand.OpenSettings(SettingsPage.MAIN)
            "open battery settings" -> return NativeCommand.OpenSettings(SettingsPage.BATTERY)
            "open wifi settings", "open wi-fi settings" -> return NativeCommand.OpenSettings(SettingsPage.WIFI)
            "open bluetooth settings", "show bluetooth settings" -> return NativeCommand.OpenSettings(SettingsPage.BLUETOOTH)
            "show wifi settings", "show wi-fi settings" -> return NativeCommand.OpenSettings(SettingsPage.WIFI)
            "open display settings", "show display settings" -> return NativeCommand.OpenSettings(SettingsPage.DISPLAY)
            "whatsapp", "files", "phone" -> return NativeCommand.Launch(text)
        }
        parseTimer(text)?.let { return it }
        for ((prefix, change) in listOf("make it " to TimerChange.REPLACE, "add " to TimerChange.ADD, "subtract " to TimerChange.SUBTRACT)) {
            if (text.startsWith(prefix)) {
                return parseTimer("set a timer for " + text.removePrefix(prefix))?.let { NativeCommand.TimerEdit(change, it.seconds) }
            }
        }
        OfflineMath.evaluate(text)?.let { return NativeCommand.Calculation(it.expression, it.result) }
        alarm.matchEntire(text)?.let {
            val hour = number(it.groupValues[1]) ?: return null
            val minute = it.groupValues[2].takeIf(String::isNotEmpty)?.let(::number)
            if (hour !in 1..12 || (it.groupValues[2].isNotEmpty() && (minute == null || minute !in 0..59))) return null
            val offset = if (it.groupValues[3] == "pm") 12 else 0
            return NativeCommand.Alarm(hour % 12 + offset, minute ?: 0)
        }
        val app = launch.matchEntire(text)?.groupValues?.get(1) ?: return null
        if (app.split(' ').any { it in compoundWords }) return null
        return NativeCommand.Launch(app)
    }

    private fun parseTimer(text: String): NativeCommand.Timer? {
        val match = timer.matchEntire(text) ?: return null
        val amount = number(match.groupValues[1]) ?: return null
        val multiplier = when (match.groupValues[2]) {
            "second" -> 1
            "minute" -> 60
            else -> 3600
        }
        return (amount * multiplier).takeIf { it in 1..3600 }?.let { NativeCommand.Timer(it) }
    }

    internal fun number(raw: String): Int? {
        val normalized = raw.replace('-', ' ')
        if (normalized.matches(Regex("[0-9]{1,3}"))) return normalized.toInt()
        if (normalized == "one hundred") return 100
        val small = units.indexOf(normalized)
        if (small >= 0) return small
        val words = normalized.split(' ')
        if (words.size !in 1..2) return null
        val tensIndex = tens.indexOf(words[0])
        if (tensIndex < 0) return null
        val ones = if (words.size == 1) 0 else units.indexOf(words[1]).takeIf { it in 1..9 } ?: return null
        return (tensIndex + 2) * 10 + ones
    }
}

/** A preview never executes directly. An unlocked physical tap consumes it at most once. */
internal class ManualCommandConfirmation {
    private data class Pending(val preview: RecognitionPreview, val expiresAt: Long)
    private var pending: Pending? = null

    fun offer(preview: RecognitionPreview, now: Long) {
        pending = if (preview.instruction != null) Pending(preview, now + 20_000) else null
    }

    fun cancel() { pending = null }

    fun consume(now: Long, unlocked: Boolean, current: (SessionToken) -> Boolean): NativeCommand? {
        val candidate = pending
        cancel()
        if (candidate == null || now >= candidate.expiresAt || !unlocked || !current(candidate.preview.session)) return null
        return candidate.preview.instruction
    }
}
