package com.mangoloads.siri

/** Bounded, whole-utterance patterns. This is text parsing, not acoustic confidence. */
internal object CorePhraseGrammar {
    private val timerPrefix = Regex("^(?:set|start)(?: a)? (?:timer|countdown) (?:for|of) (.+)$")
    private val timerSuffix = Regex("^(?:set|start)(?: a)? (.+) (?:timer|countdown)$")
    private val standaloneTimer = Regex("^(.+) (?:timer|countdown)$")
    private val bareTimer = Regex("^(?:timer|countdown)(?: for)? (.+)$")
    private val remind = Regex("^remind me in (.+)$")
    private val onTimer = Regex("^set (.+) on the timer$")
    private val durationPart = Regex("([a-z0-9 -]+?) (seconds?|secs?|minutes?|mins?|hours?|hrs?)(?: |$)")
    private val absolute = Regex("^(?:(?:set|increase|raise|change|turn)(?: the)? )?(?:screen )?brightness (?:to|at) (.+?)(?: percent| per cent| ?%)$")
    private val volumeAbsolute = Regex("^(?:(?:set|turn|change)(?: the)? )?(?:media )?volume (?:to |at )?(.+?)(?: percent| per cent| ?%)$")
    private val aliases = mapOf(
        "turn brightness all the way up" to DeviceControl.BRIGHTNESS,
        "maximum brightness" to DeviceControl.BRIGHTNESS, "full brightness" to DeviceControl.BRIGHTNESS,
        "make the screen as bright as possible" to DeviceControl.BRIGHTNESS,
        "brighten the screen" to DeviceControl.BRIGHTNESS_UP, "turn up brightness" to DeviceControl.BRIGHTNESS_UP,
        "turn up the brightness" to DeviceControl.BRIGHTNESS_UP,
        "dim the screen" to DeviceControl.BRIGHTNESS_DOWN, "lower brightness" to DeviceControl.BRIGHTNESS_DOWN,
        "turn down brightness" to DeviceControl.BRIGHTNESS_DOWN, "turn down the brightness" to DeviceControl.BRIGHTNESS_DOWN,
        "turn up the volume" to DeviceControl.VOLUME_UP, "turn up volume" to DeviceControl.VOLUME_UP,
        "turn down the volume" to DeviceControl.VOLUME_DOWN, "turn down volume" to DeviceControl.VOLUME_DOWN,
        "resume the music" to DeviceControl.MEDIA_PLAY, "resume the video" to DeviceControl.MEDIA_PLAY,
        "pause the music" to DeviceControl.MEDIA_PAUSE, "skip to the next track" to DeviceControl.MEDIA_NEXT,
        "go to the previous track" to DeviceControl.MEDIA_PREVIOUS,
        "mute the volume" to DeviceControl.VOLUME_MUTE, "unmute the volume" to DeviceControl.VOLUME_UNMUTE,
        "mute audio" to DeviceControl.VOLUME_MUTE, "mute media" to DeviceControl.VOLUME_MUTE,
        "unmute audio" to DeviceControl.VOLUME_UNMUTE, "unmute media" to DeviceControl.VOLUME_UNMUTE,
        "louder" to DeviceControl.LOUDER, "quieter" to DeviceControl.QUIETER,
        "play or pause" to DeviceControl.MEDIA_TOGGLE, "toggle playback" to DeviceControl.MEDIA_TOGGLE,
        "pause the movie" to DeviceControl.MEDIA_PAUSE, "pause the video" to DeviceControl.MEDIA_PAUSE,
        "stop playing" to DeviceControl.MEDIA_PAUSE, "continue playing" to DeviceControl.MEDIA_PLAY,
        "play the music" to DeviceControl.MEDIA_PLAY, "skip this song" to DeviceControl.MEDIA_NEXT,
        "go back a track" to DeviceControl.MEDIA_PREVIOUS,
        "switch on torch" to DeviceControl.TORCH_ON, "turn on torch" to DeviceControl.TORCH_ON,
        "torch on" to DeviceControl.TORCH_ON, "switch off torch" to DeviceControl.TORCH_OFF,
        "turn off torch" to DeviceControl.TORCH_OFF, "torch off" to DeviceControl.TORCH_OFF
    )

    fun parse(text: String): NativeCommand? {
        if (text.length > 120 || text.isBlank()) return null
        aliases[text]?.let { return NativeCommand.Device(it, if (it == DeviceControl.BRIGHTNESS) 100 else 0) }
        when (text) {
            "how much time is left", "how long until the timer ends", "check my timer", "check timers",
            "what is the time left on the timer", "how much time is left on my timer" ->
                return NativeCommand.TimerQuery
            "cancel my timer", "stop my timer", "stop the timer", "cancel the timer", "stop timer" ->
                return NativeCommand.TimerEdit(TimerChange.CANCEL)
            "turn volume to half", "volume half" -> return NativeCommand.Device(DeviceControl.VOLUME_SET, 50)
            "set brightness to maximum" -> return NativeCommand.Device(DeviceControl.BRIGHTNESS, 100)
        }
        absolute.matchEntire(text)?.let {
            val n = NativeCommandParser.number(it.groupValues[1]) ?: return null
            return n.takeIf { v -> v in 10..100 }?.let { v -> NativeCommand.Device(DeviceControl.BRIGHTNESS, v) }
        }
        volumeAbsolute.matchEntire(text)?.let {
            val n = NativeCommandParser.number(it.groupValues[1]) ?: return null
            return n.takeIf { v -> v in 0..100 }?.let { v -> NativeCommand.Device(DeviceControl.VOLUME_SET, v) }
        }
        return sequenceOf(timerPrefix, timerSuffix, standaloneTimer, bareTimer, remind, onTimer)
            .mapNotNull { it.matchEntire(text)?.groupValues?.get(1) }
            .mapNotNull(::durationSeconds).firstOrNull()?.let { NativeCommand.Timer(it) }
    }

    /** Units must descend and occur once. Limit matches the existing direct-action contract. */
    internal fun durationSeconds(raw: String): Int? {
        val text = raw.replace(Regex("(?<=[a-z0-9])-(?=[a-z0-9])"), " ").trim()
        var cursor = 0
        var previous = Int.MAX_VALUE
        var total = 0L
        while (cursor < text.length) {
            if (cursor > 0 && text.startsWith("and ", cursor)) cursor += 4
            if (cursor >= text.length) return null
            val part = durationPart.find(text, cursor)?.takeIf { it.range.first == cursor } ?: return null
            val amount = NativeCommandParser.number(part.groupValues[1].trim()) ?: return null
            val unit = when (part.groupValues[2].take(1)) { "h" -> 3600; "m" -> 60; else -> 1 }
            if (amount <= 0 || unit >= previous) return null
            total += amount.toLong() * unit
            if (total > 3600) return null
            previous = unit
            cursor = part.range.last + 1
        }
        return total.takeIf { it in 1..3600 }?.toInt()
    }
}
