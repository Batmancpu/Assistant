package com.mangoloads.siri
import org.junit.Assert.*
import org.junit.Test
class WakeBackgroundTaskTest {
    @Test fun everySupportedTaskRoutesWithBoundedTypedArguments() {
        for (raw in listOf("set timer for five minutes", "start a timer for five minutes", "play music", "next song", "flashlight on",
            "make it thirty seconds", "pause timer", "open files", "open wifi settings", "set an alarm for seven am",
            "remind me tomorrow at seven am to buy milk", "prepare a call", "calculate two plus two", "cancel")) {
            val command = NativeCommandParser.parse(raw) ?: error(raw)
            val task = WakeBackgroundTask.from(command) ?: error(raw)
            assertNotNull(task.native())
        }
        assertNull(WakeBackgroundTask("device", 100, "VOLUME_UP").native())
        assertNull(WakeBackgroundTask("launch", 0, "foo and bar").native())
        assertNull(WakeBackgroundTask("communication", 1, "SMS").native())
        assertNull(WakeBackgroundTask("timer_edit", 1, "CANCEL").native())
    }
    @Test fun directAuthorityRemainsBounded() {
        val volume = WakeBackgroundTask("device", 0, "VOLUME_UP")
        assertFalse(volume.automatic(WakeCommandOrigin.NATIVE_VERIFIED, true, true, false))
        assertTrue(volume.automatic(WakeCommandOrigin.NATIVE_VERIFIED, true, false, true))
        assertFalse(volume.automatic(WakeCommandOrigin.PERSONAL, true, true, true))
        assertFalse(volume.automatic(WakeCommandOrigin.REVIEW_ONLY, true, true, true))
        for (task in listOf(WakeBackgroundTask("launch", 0, "files"), WakeBackgroundTask("communication",0,"DIAL"),
            WakeBackgroundTask("timer_edit",0,"CANCEL"))) assertFalse(task.automatic(WakeCommandOrigin.NATIVE_VERIFIED,true,true,true))
    }
}
