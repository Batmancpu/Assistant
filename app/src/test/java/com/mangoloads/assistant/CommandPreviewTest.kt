package com.mangoloads.assistant
import org.junit.Assert.*
import org.junit.Test

class CommandPreviewTest {
    @Test fun exactCommands() {
        assertEquals("OPEN_WHATSAPP", CommandPreview.classify(" OPEN   WhatsApp. "))
        assertEquals("MEDIA_PAUSE", CommandPreview.classify("Pause the music"))
        assertEquals("OPEN_FILES", CommandPreview.classify("Files"))
    }
    @Test fun neverInferUnapprovedActions() {
        listOf("", "send a gif", "open whatsapp and send a message", "do not open whatsapp",
            "delete files", "pause and send", "open", "whats", "send it", "confirm", "transfer money",
            "play around", "turn off mobile data").forEach { assertNull(it, CommandPreview.classify(it)) }
    }
}
