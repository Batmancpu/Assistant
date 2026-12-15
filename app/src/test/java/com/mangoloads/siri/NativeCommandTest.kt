package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class NativeCommandTest {
    @Test fun parsesFullCommandsAndExplicitNumbers() {
        assertEquals(NativeCommand.Launch("whatsapp"), NativeCommandParser.parse("WhatsApp"))
        assertEquals(NativeCommand.OpenSettings(SettingsPage.BATTERY), NativeCommandParser.parse("open battery settings"))
        assertEquals(NativeCommand.Timer(300), NativeCommandParser.parse("set a timer for five minutes"))
        assertEquals(NativeCommand.Timer(25), NativeCommandParser.parse("set a timer for twenty-five seconds"))
        assertEquals(NativeCommand.Alarm(19, 30), NativeCommandParser.parse("set an alarm for 7:30 PM"))
        assertEquals(NativeCommand.Alarm(0, 0), NativeCommandParser.parse("set an alarm for twelve am"))
    }

    @Test fun normalizedTextFeedsTypedParserAndPreviewWithoutChangingMeaning() {
        val normalized = NativeCommandParser.normalize("  Could you please set a timer for five minutes?!  ")
        assertEquals("set a timer for five minutes", normalized)
        assertEquals(NativeCommand.Timer(300), NativeCommandParser.parseNormalized(normalized))
        assertEquals(NativeCommandParser.parse("Open   Files."), NativeCommandParser.parseNormalized(
            NativeCommandParser.normalize("Open   Files.")))
        assertEquals("OPEN_FILES", CommandPreview.classifyNormalized(NativeCommandParser.normalize("Open   Files.")))
    }

    @Test fun mediaPlaybackCannotProvideAutomaticCommandAuthority() {
        assertTrue(WakeDispatchPolicy.automaticAuthorityAllowed(false))
        assertFalse(WakeDispatchPolicy.automaticAuthorityAllowed(true))
    }

    @Test fun rejectsAmbiguousUnsafeCompoundAndOutOfRangeInput() {
        listOf("set a timer for five", "set a timer for two hours", "set a timer for 0 minutes",
            "set an alarm for seven", "set an alarm for 7:60 pm", "set an alarm for 13 am",
            "open whatsapp and send a message", "open whatsapp then send", "do not open files",
            "send a gif", "delete my photos", "call alice", "yes confirm", "open ../../mail",
            "open files or whatsapp", "open", "open package.com").forEach {
            assertNull(it, NativeCommandParser.parse(it))
        }
    }

    @Test fun previewRequiresUnlockedFreshAndSingleUsePhysicalConsumption() {
        val gate = AudioGate().apply { enable(true) }
        val token = gate.activate()!!
        assertTrue(gate.capturing(token))
        assertTrue(gate.finalizing(token))
        val preview = gate.finish(token, "open files")!!
        assertEquals(RecognitionEvidence.UNVERIFIED_ENDPOINT, preview.evidence)
        val confirmation = ManualCommandConfirmation()
        confirmation.offer(preview, 100)
        assertNull(confirmation.consume(200, false, gate::current))
        assertNull(confirmation.consume(200, true, gate::current))
        confirmation.offer(preview, 100)
        assertNull(confirmation.consume(20_100, true, gate::current))
        confirmation.offer(preview, 100)
        assertEquals(NativeCommand.Launch("files"), confirmation.consume(200, true, gate::current))
        assertNull(confirmation.consume(201, true, gate::current))
        confirmation.offer(preview, 100)
        gate.disable()
        assertNull(confirmation.consume(200, true, gate::current))
    }
}
