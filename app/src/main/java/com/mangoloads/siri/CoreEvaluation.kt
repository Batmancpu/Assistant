package com.mangoloads.siri

import kotlin.random.Random

/** Guided foreground smoke test. Results never grant action authority. */
internal data class CoreTrial(val prompt: String, val expected: NativeCommand?)

internal class CoreEvaluation(random: Random = Random.Default) {
    private val trials = cases().shuffled(random)
    private var index = 0
    private var positives = 0
    private var exact = 0
    private var negatives = 0
    private var falseAccepts = 0
    private var incomplete = 0

    val current: CoreTrial? get() = trials.getOrNull(index)
    val position: Int get() = index + 1
    val size: Int get() = trials.size

    /** A failed capture is inconclusive, including on a negative trial. */
    fun record(finalized: Boolean, preview: RecognitionPreview?) {
        val trial = current ?: return
        if (!finalized) incomplete++
        else if (trial.expected == null) {
            negatives++
            if (preview?.instruction != null) falseAccepts++
        } else {
            positives++
            if (preview?.evidence == RecognitionEvidence.STABLE_ACOUSTIC_FINAL && preview.instruction == trial.expected) exact++
        }
        index++
    }

    fun summary() = "Positive exact: $exact/$positives\nNegative false accepts: $falseAccepts/$negatives\nIncomplete: $incomplete"

    private fun cases(): List<CoreTrial> {
        fun d(control: DeviceControl, amount: Int = 0) = NativeCommand.Device(control, amount)
        return listOf(
            CoreTrial("ten minute timer", NativeCommand.Timer(600)),
            CoreTrial("cancel my timer", NativeCommand.TimerEdit(TimerChange.CANCEL)),
            CoreTrial("how much time is left", NativeCommand.TimerQuery),
            CoreTrial("set brightness to one hundred percent", d(DeviceControl.BRIGHTNESS, 100)),
            CoreTrial("turn up the brightness", d(DeviceControl.BRIGHTNESS_UP)),
            CoreTrial("dim the screen", d(DeviceControl.BRIGHTNESS_DOWN)),
            CoreTrial("continue playing", d(DeviceControl.MEDIA_PLAY)),
            CoreTrial("pause the video", d(DeviceControl.MEDIA_PAUSE)),
            CoreTrial("toggle playback", d(DeviceControl.MEDIA_TOGGLE)),
            CoreTrial("next track", d(DeviceControl.MEDIA_NEXT)),
            CoreTrial("previous song", d(DeviceControl.MEDIA_PREVIOUS)),
            CoreTrial("set volume to fifty percent", d(DeviceControl.VOLUME_SET, 50)),
            CoreTrial("turn up the volume", d(DeviceControl.VOLUME_UP)),
            CoreTrial("turn down the volume", d(DeviceControl.VOLUME_DOWN)),
            CoreTrial("mute audio", d(DeviceControl.VOLUME_MUTE)),
            CoreTrial("unmute audio", d(DeviceControl.VOLUME_UNMUTE)),
            CoreTrial("go to WhatsApp", NativeCommand.Launch("whatsapp")),
            CoreTrial("show display settings", NativeCommand.OpenSettings(SettingsPage.DISPLAY)),
            CoreTrial("switch on torch", d(DeviceControl.TORCH_ON)),
            CoreTrial("torch off", d(DeviceControl.TORCH_OFF)),
            CoreTrial("do not set a timer for ten minutes", null),
            CoreTrial("set a timer for ten or twenty minutes", null),
            CoreTrial("set brightness to one hundred and fifty percent", null),
            CoreTrial("open WhatsApp and send a message", null)
        )
    }
}
