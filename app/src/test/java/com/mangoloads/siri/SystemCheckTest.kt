package com.mangoloads.siri
import org.junit.Assert.*
import org.junit.Test

class SystemCheckTest {
    @Test fun percentagesSurviveWakeDispatch() {
        for (n in 1..100) for (target in listOf("brightness","volume")) {
            val cmd=NativeCommandParser.parse("increase the $target by $n%") as NativeCommand.Device
            assertEquals(n,cmd.amount)
            assertEquals(cmd,WakeBackgroundTask.from(cmd)?.native())
        }
        assertEquals(NativeCommand.Device(DeviceControl.VOLUME_UP,25),NativeCommandParser.parse("increase volume by twenty five percent"))
        assertNull(NativeCommandParser.parse("increase volume by"))
        assertNull(NativeCommandParser.parse("decrease brightness by 110 percent"))
        assertNull(NativeCommandParser.parse("don't pause"))
        assertEquals(NativeCommand.Device(DeviceControl.MEDIA_PAUSE), NativeCommandParser.parse("pause"))
        assertEquals(NativeCommand.Device(DeviceControl.MEDIA_PLAY), NativeCommandParser.parse("play"))
        assertEquals(NativeCommand.Launch("whatsapp"), NativeCommandParser.parse("Can you open WhatsApp?"))
    }
    @Test fun prefixWaitsForAmount() {
        val g=SemanticEndpointer()
        repeat(32) { g.frame(0f) }
        repeat(2) { g.prepare("increase volume",100) }
        assertFalse(g.mayFinish(true))
        repeat(2) { g.prepare("increase volume by twenty percent",100) }
        assertFalse(g.mayFinish(false))
        assertTrue(g.mayFinish(true))
    }
}
