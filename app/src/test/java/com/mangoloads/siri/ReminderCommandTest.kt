package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class ReminderCommandTest {
    @Test fun parsesBoundedReminderAndTimeCalculations() {
        assertEquals(NativeCommand.ReminderDraft(true, 19, 30, "water plants"),
            NativeCommandParser.parse("remind me tomorrow at seven thirty pm to water plants"))
        assertNull(NativeCommandParser.parse("remind me tomorrow at seven to water plants"))
        assertNull(NativeCommandParser.parse("remind me tomorrow at seven am to"))
        assertEquals("150 minutes", OfflineMath.evaluate("two hours plus thirty minutes")?.result)
        assertEquals("12 inches", OfflineMath.evaluate("convert one foot to inches")?.result)
    }
}
