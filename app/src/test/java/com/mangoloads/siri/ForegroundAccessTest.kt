package com.mangoloads.siri

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundAccessTest {
    @Test fun unlockedForegroundIsAllowed() {
        assertTrue(ForegroundAccess.allowed(true, false))
    }
    @Test fun backgroundOrLockedOrUnknownIsRejected() {
        assertFalse(ForegroundAccess.allowed(false, false))
        assertFalse(ForegroundAccess.allowed(true, true))
        assertFalse(ForegroundAccess.allowed(true, null))
        assertFalse(ForegroundAccess.allowed(false, true))
    }
    @Test fun settingsReturnDoesNotRequireAnAppCredentialOrTimeout() {
        assertTrue(ForegroundAccess.allowed(true, false))
        assertFalse(ForegroundAccess.allowed(false, false))
        assertTrue(ForegroundAccess.allowed(true, false))
    }
}
