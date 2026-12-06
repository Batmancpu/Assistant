package com.mangoloads.siri
import org.junit.Assert.*
import org.junit.Test
class WakeRecoveryPolicyTest {
    @Test fun nativeKwsCanRecoverMistranscribedPrefixForReviewOnly() {
        assertEquals("set a timer for five minutes", WakeDispatchPolicy.reviewTail("everyday set a timer for five minutes"))
        assertEquals("open files", WakeDispatchPolicy.reviewTail("he friday open files"))
        assertNull(WakeTrialCommand.fullCommand("everyday set a timer for five minutes"))
        assertFalse(WakeDispatchPolicy.automatic(WakeCommandOrigin.REVIEW_ONLY, true, true))
        assertNull(NativeCommandParser.parse(WakeDispatchPolicy.reviewTail("don't set a timer for five minutes")))
        assertNull(NativeCommandParser.parse(WakeDispatchPolicy.reviewTail("open files and set a timer for five minutes")))
    }
}
