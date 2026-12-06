package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class LiveSetupAndWakeTrialTest {
    @Test fun foregroundAccessRejectsDeviceLockAndNeverRequiresAppAuthentication() {
        assertTrue(ForegroundAccess.allowed(true, false))
        // Leaving for Android settings suspends all foreground operations.
        assertFalse(ForegroundAccess.allowed(false, false))
        // Returning on an unlocked device needs no credential or grace timer.
        assertTrue(ForegroundAccess.allowed(true, false))
        assertFalse(ForegroundAccess.allowed(true, true))
        assertFalse(ForegroundAccess.allowed(true, null))
        assertFalse(ForegroundAccess.allowed(false, true))
        assertTrue(ForegroundAccess.allowed(true, false))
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

    @Test fun supervisedCollectionDoesNotDependOnExistingRecognition() {
        assertTrue(WakePracticeAcceptance.collect(0, "", true))
        assertTrue(WakePracticeAcceptance.collect(20, "unmatched", true))
        assertTrue(WakePracticeAcceptance.collect(25, "Hey Friday", true))
        assertFalse(WakePracticeAcceptance.collect(0, "Hey Friday Hey Friday", true))
        assertFalse(WakePracticeAcceptance.collect(0, "", false))
        assertFalse(WakePracticeAcceptance.collect(30, "", true))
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

    @Test fun exactIsolatedWakeSupportsFreshCommandButPersonalPreviewCannotDispatch() {
        val raw = "increase the brightness"
        val parsed = NativeCommandParser.parse(raw)!!
        assertTrue(WakeTrialCommand.isWakeOnly("Hey Friday!"))
        assertFalse(WakeTrialCommand.isWakeOnly("Friday"))
        assertFalse(WakeTrialCommand.isWakeOnly("Hey Friday open files"))
        assertFalse(WakeTrialCommand.isWakeOnly("don't hey Friday"))
        assertEquals(raw, WakeTrialCommand.trialText(raw, false, true))
        assertEquals(WakeTrialCommand("brightness_up", 0), WakeTrialCommand.directAfterWake(raw, parsed, false, true))
        assertNull(WakeTrialCommand.directAfterWake(raw, parsed, false, false))
        assertNull(WakeTrialCommand.directAfterWake(raw, parsed, true, true))
        assertNull(WakeTrialCommand.directAfterWake(raw, NativeCommand.Launch("files"), false, true))
    }

    @Test fun manualResumeRequiresOriginalPermitAndAllLiveGuards() {
        assertFalse(ManualWakeResumePolicy.matches(null, null))
        assertFalse(ManualWakeResumePolicy.matches("old", "new"))
        assertTrue(ManualWakeResumePolicy.matches("one", "one"))
        assertTrue(ManualWakeResumePolicy.eligible(true, true, true, true, true, true, true))
        for (i in 0..6) {
            val a = BooleanArray(7) { it != i }
            assertFalse(ManualWakeResumePolicy.eligible(a[0], a[1], a[2], a[3], a[4], a[5], a[6]))
        }
    }

    @Test fun wakeDispatchSeparatesTrustedWakeAndExplicitPersonalConsent() {
        assertTrue(WakeDispatchPolicy.automatic(WakeCommandOrigin.NATIVE_VERIFIED, true, false))
        assertFalse(WakeDispatchPolicy.automatic(WakeCommandOrigin.PERSONAL, true, false))
        assertTrue(WakeDispatchPolicy.automatic(WakeCommandOrigin.PERSONAL, true, true))
        for (origin in WakeCommandOrigin.entries) assertFalse(WakeDispatchPolicy.automatic(origin, false, true))
        assertFalse(WakeDispatchPolicy.automatic(WakeCommandOrigin.REVIEW_ONLY, true, true))
        assertTrue(WakeDispatchPolicy.reviewFresh(100, 20100))
        assertFalse(WakeDispatchPolicy.reviewFresh(100, 20101))
        assertFalse(WakeDispatchPolicy.reviewFresh(100, 99))
        assertTrue(WakeDispatchPolicy.canRetryAfterWake("he Friday"))
        assertTrue(WakeDispatchPolicy.canRetryAfterWake("everyday"))
        assertFalse(WakeDispatchPolicy.canRetryAfterWake("don't set timer"))
        assertFalse(WakeDispatchPolicy.canRetryAfterWake("set a timer for five minutes"))
        assertFalse(WakeDispatchPolicy.canRetryAfterWake("open files"))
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
