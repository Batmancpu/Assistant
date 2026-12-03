package com.mangoloads.siri

import java.util.Locale

sealed interface NativeCommand {
    val label: String
    data class Communication(val channel: CommunicationChannel) : NativeCommand {
        override val label = "Choose recipient · ${channel.label}"
    }
    data class Launch(val app: String) : NativeCommand { override val label = "Open $app" }
    data class OpenSettings(val destination: SettingsPage) : NativeCommand {
        override val label = "Open ${destination.label}"
    }
    data class Timer(val seconds: Int) : NativeCommand {
        override val label = "Open a ${seconds}-second timer in Clock"
    }
    data class Alarm(val hour: Int, val minute: Int) : NativeCommand {
        override val label = "Open an alarm for %02d:%02d in Clock".format(Locale.ROOT, hour, minute)
    }
}

enum class SettingsPage(val label: String) {
    MAIN("Settings"), BATTERY("battery settings"), WIFI("Wi-Fi settings"), BLUETOOTH("Bluetooth settings")
}

internal object NativeCommandParser {
    private val units = listOf("zero", "one", "two", "three", "four", "five", "six", "seven",
        "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
        "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val timer = Regex("set a timer for ([a-z0-9 -]+) (second|minute|hour)s?")
    private val alarm = Regex("set an alarm for ([a-z0-9-]+)(?:[: ]([a-z0-9-]+))? (am|pm)")
    private val launch = Regex("(?:open|launch) ([a-z0-9]+(?: [a-z0-9]+){0,4})")
    private val compoundWords = setOf("and", "then", "or", "not", "don't", "send", "call",
        "delete", "pay", "post", "share", "transfer", "confirm", "message")

    fun parse(raw: String): NativeCommand? {
        if (raw.length > 120) return null
        val text = raw.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
        when (text) {
            "prepare a call" -> return NativeCommand.Communication(CommunicationChannel.DIAL)
            "prepare a text" -> return NativeCommand.Communication(CommunicationChannel.SMS)
            "prepare a whatsapp message" -> return NativeCommand.Communication(CommunicationChannel.WHATSAPP)
            "prepare a whatsapp video call" -> return NativeCommand.Communication(CommunicationChannel.WHATSAPP_VIDEO)
            "settings", "open settings" -> return NativeCommand.OpenSettings(SettingsPage.MAIN)
            "open battery settings" -> return NativeCommand.OpenSettings(SettingsPage.BATTERY)
            "open wifi settings", "open wi-fi settings" -> return NativeCommand.OpenSettings(SettingsPage.WIFI)
            "open bluetooth settings" -> return NativeCommand.OpenSettings(SettingsPage.BLUETOOTH)
            "whatsapp", "files", "phone" -> return NativeCommand.Launch(text)
        }
        timer.matchEntire(text)?.let {
            val amount = number(it.groupValues[1]) ?: return null
            val multiplier = when (it.groupValues[2]) {
                "second" -> 1
                "minute" -> 60
                else -> 3600
            }
            val seconds = amount * multiplier
            return if (seconds in 1..3600) NativeCommand.Timer(seconds) else null
        }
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

    private fun number(raw: String): Int? {
        val normalized = raw.replace('-', ' ')
        if (normalized.matches(Regex("[0-9]{1,3}"))) return normalized.toInt()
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
