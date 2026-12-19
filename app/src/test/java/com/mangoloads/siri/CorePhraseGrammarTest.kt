package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class CorePhraseGrammarTest {
    @Test fun naturalTimerPhrasesShareOneTypedAction() {
        val phrases = listOf("set a timer for ten minutes", "ten minute timer", "timer ten minutes",
            "start a ten minute timer", "start a timer for ten minutes", "remind me in ten minutes",
            "start a ten minute countdown", "countdown for ten minutes", "set ten minutes on the timer",
            "Could you please set a timer for 10 mins?")
        phrases.forEach {
            assertEquals(it, NativeCommand.Timer(600), NativeCommandParser.parse(it))
            val tail = WakeTrialCommand.fullCommand("Hey Friday, $it")!!
            assertEquals(it, NativeCommand.Timer(600), NativeCommandParser.parse(tail))
        }
        assertEquals(NativeCommand.Timer(150), NativeCommandParser.parse("timer two minutes and thirty seconds"))
        assertEquals(NativeCommand.Timer(90), NativeCommandParser.parse("timer one minute thirty seconds"))
        assertEquals(NativeCommand.Timer(1200), NativeCommandParser.parse("set a timer for twenty minutes"))
    }

    @Test fun typedControlsAndQueriesRoundTrip() {
        val examples = mapOf(
            "increase brightness to 100 percent" to NativeCommand.Device(DeviceControl.BRIGHTNESS, 100),
            "full brightness" to NativeCommand.Device(DeviceControl.BRIGHTNESS, 100),
            "increase brightness by 20 percent" to NativeCommand.Device(DeviceControl.BRIGHTNESS_UP, 20),
            "set volume to fifty percent" to NativeCommand.Device(DeviceControl.VOLUME_SET, 50),
            "turn volume to half" to NativeCommand.Device(DeviceControl.VOLUME_SET, 50),
            "mute audio" to NativeCommand.Device(DeviceControl.VOLUME_MUTE),
            "unmute audio" to NativeCommand.Device(DeviceControl.VOLUME_UNMUTE),
            "toggle playback" to NativeCommand.Device(DeviceControl.MEDIA_TOGGLE),
            "skip this song" to NativeCommand.Device(DeviceControl.MEDIA_NEXT),
            "switch off torch" to NativeCommand.Device(DeviceControl.TORCH_OFF),
            "how much time is left" to NativeCommand.TimerQuery,
            "cancel my timer" to NativeCommand.TimerEdit(TimerChange.CANCEL),
            "take me to WhatsApp" to NativeCommand.Launch("whatsapp")
        )
        examples.forEach { (phrase, expected) ->
            val parsed = NativeCommandParser.parse(phrase)
            assertEquals(phrase, expected, parsed)
            assertEquals(phrase, expected, WakeBackgroundTask.from(parsed!!)!!.native())
        }
        assertNull(WakeBackgroundTask("device", 0, "VOLUME_SET").native())
        assertNull(WakeBackgroundTask("volume_set", 101).native())
    }

    @Test fun rejectsIncompleteAmbiguousAndNegatedPhrases() {
        listOf("don't set a timer for ten minutes", "set a timer for ten or twenty minutes",
            "set a timer for ten", "timer ten minutes and", "timer one second two minutes",
            "timer two minutes two minutes", "set a timer for two hours", "set brightness to 150 percent",
            "increase brightness by zero percent", "remind me to buy milk in ten minutes",
            "set a timer for ten minutes actually twenty minutes", "open files and send a message",
            "pause music then open files", "Hey Friday").forEach {
            assertNull(it, NativeCommandParser.parse(it))
        }
    }
}
