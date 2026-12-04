package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class WakeTailTest {
    @Test fun trimsOnlyKnownWakeResidueWithoutEditingCommandContent() {
        assertEquals("set a timer for twenty minutes", WakeTail.command("Hey Friday, set a timer for twenty minutes"))
        assertEquals("open files", WakeTail.command("Friday open files"))
        assertEquals("open files", WakeTail.command("day open files"))
        assertEquals("open Friday files", WakeTail.command("open Friday files"))
        assertEquals("daylight settings", WakeTail.command("daylight settings"))
    }
}
