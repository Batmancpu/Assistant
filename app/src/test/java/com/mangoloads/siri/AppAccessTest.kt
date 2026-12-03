package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class AppAccessTest {
    @Test fun onlyCurrentSuccessfulPromptUnlocks() {
        val access = AppAccess()
        assertFalse(access.unlocked)
        val cancelled = access.begin()!!
        assertNull(access.begin())
        assertTrue(access.finish(cancelled, false))
        val active = access.begin()!!
        assertFalse(access.finish(cancelled, true))
        assertFalse(access.unlocked)
        assertTrue(access.finish(active, true))
        assertTrue(access.unlocked)
        assertNull(access.begin())
    }

    @Test fun backgroundAndRecreationRejectLateSuccess() {
        val access = AppAccess()
        val attempt = access.begin()!!
        access.lock()
        assertFalse(access.finish(attempt, true))
        assertFalse(access.unlocked)
        assertFalse(AppAccess().finish(attempt, true))
        assertTrue(access.finish(access.begin()!!, true))
        access.lock()
        assertFalse(access.unlocked)
    }
}
