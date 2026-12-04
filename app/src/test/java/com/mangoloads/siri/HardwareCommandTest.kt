package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class HardwareCommandTest {
    @Test fun parsesOnlyBoundedHardwareCommands() {
        assertEquals(NativeCommand.Device(DeviceControl.BRIGHTNESS, 25), NativeCommandParser.parse("set brightness to twenty-five percent"))
        assertEquals(NativeCommand.Device(DeviceControl.LOUDER), NativeCommandParser.parse("make it louder"))
        assertEquals(NativeCommand.Device(DeviceControl.MEDIA_PAUSE), NativeCommandParser.parse("pause music"))
        listOf("set brightness to nine percent", "set brightness to 101 percent", "pause music and open files",
            "turn on mobile data", "turn on flashlight please then send").forEach { assertNull(NativeCommandParser.parse(it)) }
    }
}
