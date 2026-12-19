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

    @Test fun allTwentyCoreIntentsHaveWholeUtteranceCoverage() {
        fun device(control: DeviceControl, amount: Int = 0) = NativeCommand.Device(control, amount)
        val cases = listOf(
            "set a timer for ten minutes" to NativeCommand.Timer(600),
            "cancel my timer" to NativeCommand.TimerEdit(TimerChange.CANCEL),
            "how long until the timer ends" to NativeCommand.TimerQuery,
            "set brightness to one hundred percent" to device(DeviceControl.BRIGHTNESS, 100),
            "turn up the brightness" to device(DeviceControl.BRIGHTNESS_UP),
            "dim the screen" to device(DeviceControl.BRIGHTNESS_DOWN),
            "continue playing" to device(DeviceControl.MEDIA_PLAY),
            "pause the video" to device(DeviceControl.MEDIA_PAUSE),
            "toggle playback" to device(DeviceControl.MEDIA_TOGGLE),
            "next track" to device(DeviceControl.MEDIA_NEXT),
            "previous song" to device(DeviceControl.MEDIA_PREVIOUS),
            "set volume to fifty percent" to device(DeviceControl.VOLUME_SET, 50),
            "turn up the volume" to device(DeviceControl.VOLUME_UP),
            "turn down the volume" to device(DeviceControl.VOLUME_DOWN),
            "mute audio" to device(DeviceControl.VOLUME_MUTE),
            "unmute audio" to device(DeviceControl.VOLUME_UNMUTE),
            "go to WhatsApp" to NativeCommand.Launch("whatsapp"),
            "show display settings" to NativeCommand.OpenSettings(SettingsPage.DISPLAY),
            "switch on torch" to device(DeviceControl.TORCH_ON),
            "torch off" to device(DeviceControl.TORCH_OFF)
        )
        assertEquals(20, cases.size)
        for ((phrase, expected) in cases) {
            assertEquals(phrase, expected, NativeCommandParser.parse(phrase))
            val task = WakeBackgroundTask.from(expected)
            assertNotNull(phrase, task)
            assertEquals(phrase, expected, task!!.native())
        }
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
