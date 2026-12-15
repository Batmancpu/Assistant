package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class CommunicationConfirmationTest {
    @Test fun currentReviewIsBoundToExactUnexpiredReceipt() {
        val gate = CommunicationConfirmation()
        val recipient = SelectedRecipient("Alex", "+15551234567")
        val pending = gate.prepare(recipient, CommunicationChannel.DIAL, "", 100)!!
        assertTrue(gate.isCurrent(pending, 101))
        assertFalse(gate.isCurrent(pending, pending.expiresAt))
        gate.cancel()
        assertFalse(gate.isCurrent(pending, 102))
        val replacement = gate.prepare(recipient, CommunicationChannel.DIAL, "", 103)!!
        assertFalse(gate.isCurrent(pending, 104))
        assertTrue(gate.isCurrent(replacement, 104))
    }

    private val recipient = SelectedRecipient.fromContact("Test Contact", "+1 (202) 555-0100")!!

    @Test fun onlyCurrentUnlockedUnexpiredIdentityCanBeConsumedOnce() {
        val gate = CommunicationConfirmation()
        val first = gate.prepare(recipient, CommunicationChannel.SMS, "Example", 10)!!
        val latest = gate.prepare(recipient, CommunicationChannel.DIAL, "", 20)!!
        assertNull(gate.consume(first, 21, true))
        assertSame(latest, gate.consume(latest, 21, true))
        assertNull(gate.consume(latest, 22, true))
        val locked = gate.prepare(recipient, CommunicationChannel.DIAL, "", 30)!!
        assertNull(gate.consume(locked, 31, false))
        assertNull(gate.consume(locked, 32, true))
        val expired = gate.prepare(recipient, CommunicationChannel.SMS, "Example", 5)!!
        assertNull(gate.consume(expired, 45_005, true))
    }

    @Test fun rejectsNumbersWithDialSequencesAndInvalidDrafts() {
        assertEquals("+12025550100", recipient.number)
        listOf("*1234567#", "1234567,1", "1234567;1", "++12345678", "911").forEach {
            assertNull(SelectedRecipient.fromContact("Test", it))
        }
        val gate = CommunicationConfirmation()
        assertNull(gate.prepare(recipient, CommunicationChannel.SMS, "", 0))
        assertNull(gate.prepare(recipient, CommunicationChannel.DIAL, "Unexpected", 0))
        assertNull(gate.prepare(SelectedRecipient("Test", "2025550100"), CommunicationChannel.WHATSAPP, "Example", 0))
    }

    @Test fun voiceSelectsOnlyTheFlowAndCannotConfirmDestination() {
        assertEquals(NativeCommand.Communication(CommunicationChannel.DIAL), NativeCommandParser.parse("prepare a call"))
        listOf("call Alice", "text Alice yes", "send it", "yes", "confirm", "prepare a text and send").forEach {
            assertNull(NativeCommandParser.parse(it))
        }
    }
}
