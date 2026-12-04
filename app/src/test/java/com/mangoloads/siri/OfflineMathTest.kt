package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class OfflineMathTest {
    @Test fun evaluatesExamplesAndPrecedence() {
        assertEquals("600", OfflineMath.evaluate("twelve times fifty")?.result)
        assertEquals("800", OfflineMath.evaluate("fifty times sixteen")?.result)
        assertEquals("25", OfflineMath.evaluate("two hundred divided by eight")?.result)
        assertEquals("270", OfflineMath.evaluate("eighteen percent of fifteen hundred")?.result)
        assertEquals("37", OfflineMath.evaluate("two plus five times seven")?.result)
        assertEquals("-7.5", OfflineMath.evaluate("negative two point five times three")?.result)
        assertEquals("6", OfflineMath.evaluate("-2*-3")?.result)
        assertEquals("40", OfflineMath.evaluate("twenty percent off fifty")?.result)
        assertEquals("120 minutes", OfflineMath.evaluate("convert two hours to minutes")?.result)
    }

    @Test fun rejectsExcessInvalidOrDimensionMismatch() {
        listOf("five divided by zero", "two plus", "ambiguous", "convert two feet to minutes",
            "999999999999 times 999999999999", "five or six times seven",
            "2 + -", "five plus three and open files").forEach { assertNull(it, OfflineMath.evaluate(it)) }
    }
}
