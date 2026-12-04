package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class LiveSetupAndWakeTrialTest {
    @Test fun biometricGraceExpiresAndNeverSurvivesDeviceLock() {
        val access = AppAccess()
        assertTrue(access.finish(access.begin()!!, true))
        access.background(1_000)
        access.foreground(60_999, true)
        assertTrue(access.unlocked)
        access.background(61_000)
        access.foreground(121_000, true)
        assertFalse(access.unlocked)
        assertTrue(access.finish(access.begin()!!, true))
        access.background(130_000)
        access.foreground(130_001, false)
        assertFalse(access.unlocked)
        val pending = access.begin()!!
        access.background(140_000)
        assertFalse(access.finish(pending, true))
        assertFalse(access.unlocked)
    }

    @Test fun liveTrainingSeparatesWakeMissFromCollectedPhraseAndChecksNegatives() {
        assertTrue(WakePracticeAcceptance.matches(0, "Hey Friday.", false))
        assertTrue(WakePracticeAcceptance.matches(0, "Hey Fry day", true))
        assertFalse(WakePracticeAcceptance.matches(0, "Hey fly day", false))
        assertFalse(WakePracticeAcceptance.matches(0, "Hey Friday Hey Friday", true))
        assertTrue(WakePracticeAcceptance.matches(15, "Hey Friday open settings", true))
        assertTrue(WakePracticeAcceptance.matches(25, "Friday", false))
        assertFalse(WakePracticeAcceptance.matches(25, "Hey Friday", true))
        assertTrue(WakePracticeAcceptance.matches(29, "Hey, play music.", false))
    }

    @Test fun onlyCompleteWakeAndRestrictedCommandsCanEnterHandsFreeTrial() {
        val raw = "Hey Friday, set a timer for five minutes."
        val command = WakeTrialCommand.fullCommand(raw)!!
        assertEquals(WakeTrialCommand("timer", 300), WakeTrialCommand.from(NativeCommandParser.parse(command)!!))
        assertEquals(WakeTrialCommand("brightness_up", 0), WakeTrialCommand.from(NativeCommandParser.parse("increase the brightness")!!))
        assertEquals(WakeTrialCommand("brightness_down", 0), WakeTrialCommand.from(NativeCommandParser.parse("lower the brightness")!!))
        assertNull(WakeTrialCommand.fullCommand("Friday set a timer for five minutes"))
        assertNull(WakeTrialCommand.fullCommand("day set a timer for five minutes"))
        assertNull(WakeTrialCommand.fullCommand("don't hey Friday set a timer for five minutes"))
        assertNull(NativeCommandParser.parse("do not increase the brightness"))
        assertNull(WakeTrialCommand.from(NativeCommand.Launch("files")))
        assertNull(WakeTrialCommand.from(NativeCommand.TimerEdit(TimerChange.CANCEL)))
        assertNull(WakeTrialCommand.from(NativeCommand.Communication(CommunicationChannel.DIAL)))
        assertFalse(WakeTrialCommand("timer", 3601).valid())
        assertFalse(WakeTrialCommand("brightness", 0).valid())
    }

    @Test fun finalMustAgreeWithStablePartialAndRequestMustBeFresh() {
        val gate = SemanticEndpointer()
        repeat(50) { gate.frame(0f) }
        repeat(2) { gate.prepare("set a timer for five minutes", 100) }
        assertNull(gate.stableFinal("set a timer for five minutes", false))
        assertNull(gate.stableFinal("set a timer for ten minutes", true))
        assertEquals(NativeCommand.Timer(300), gate.stableFinal("set a timer for five minutes", true))
        assertTrue(WakeTrialCommand.fresh(1000, 1100, 900))
        assertFalse(WakeTrialCommand.fresh(1000, 1100, 1000))
        assertFalse(WakeTrialCommand.fresh(1000, 4001, 0))
        assertFalse(WakeTrialCommand.fresh(1000, 999, 0))
    }
}
