package com.mangoloads.siri

import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ReminderInputTest {
    @Test fun strictDatesAndAmbiguousClockTimes() {
        val utc = ZoneId.of("UTC")
        assertNotNull(ReminderInput.parse("id", "2027-03-14 08:30", "Water plants", utc))
        assertNull(ReminderInput.parse("id", "2027-02-29 08:30", "Water plants", utc))
        assertNull(ReminderInput.parse("id", "2027-03-14 08:30", "", utc))
        assertNull(ReminderInput.parse("id", "2027-03-14 02:30", "Gap", ZoneId.of("America/New_York")))
        assertNull(ReminderInput.parse("id", "2027-11-07 01:30", "Overlap", ZoneId.of("America/New_York")))
    }
}
