package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class ManualCorePolicyTest {
    @Test fun stableForegroundControlsConsumeOnce() {
        val gate = AudioGate().apply { enable(true) }
        val token = gate.activate()!!
        gate.capturing(token); gate.finalizing(token)
        val command = NativeCommand.Device(DeviceControl.VOLUME_SET, 50)
        val preview = gate.finish(token, "set volume to fifty percent", command)!!
        assertFalse(gate.consumeDirect(preview.copy()))
        assertTrue(gate.consumeDirect(preview))
        assertFalse(gate.consumeDirect(preview))
    }

    @Test fun rejectsSensitiveAndOutOfRangeCommands() {
        listOf(NativeCommand.Communication(CommunicationChannel.DIAL),
            NativeCommand.ReminderDraft(false, 9, 0, "test"), NativeCommand.Alarm(7, 0),
            NativeCommand.Device(DeviceControl.VOLUME_SET, 101),
            NativeCommand.Device(DeviceControl.BRIGHTNESS, 0),
            NativeCommand.TimerEdit(TimerChange.ADD, 10)).forEach {
            assertFalse(it.toString(), ManualCorePolicy.eligible(it))
        }
    }
}
