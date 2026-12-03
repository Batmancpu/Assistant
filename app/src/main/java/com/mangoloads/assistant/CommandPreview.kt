package com.mangoloads.assistant

import java.util.Locale

/** Pure, fail-closed preview. No Android side effects. */
object CommandPreview {
    fun classify(raw: String): String? {
        val text = raw.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
        return when (text) {
            "whatsapp", "open whatsapp", "launch whatsapp" -> "OPEN_WHATSAPP"
            "files", "open files", "launch files" -> "OPEN_FILES"
            "settings", "open settings" -> "OPEN_SETTINGS"
            "pause", "pause music", "pause the music" -> "MEDIA_PAUSE"
            "play", "resume", "resume music" -> "MEDIA_PLAY"
            "next song", "next track" -> "MEDIA_NEXT"
            "previous song", "previous track" -> "MEDIA_PREVIOUS"
            "turn on flashlight", "turn on the flashlight" -> "TORCH_ON"
            "turn off flashlight", "turn off the flashlight" -> "TORCH_OFF"
            else -> null
        }
    }
}
