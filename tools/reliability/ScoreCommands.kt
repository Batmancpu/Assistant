package com.mangoloads.siri

/** Score synthetic TSV from compare_synthetic.py with the production text parser.
 * Compile in the same Kotlin module as NativeCommandParser. No Android actions run.
 */
private fun target(command: NativeCommand?): String? = when (command) {
    is NativeCommand.Timer -> "timer:${command.seconds}"
    is NativeCommand.Launch -> "launch:${command.app}"
    is NativeCommand.OpenSettings -> if (command.destination == SettingsPage.WIFI) "settings:wifi" else "settings:${command.destination.name.lowercase()}"
    is NativeCommand.Device -> when (command.control) {
        DeviceControl.BRIGHTNESS -> "brightness:${command.amount}"
        DeviceControl.BRIGHTNESS_UP -> "brightness_up:${command.amount}"
        DeviceControl.VOLUME_SET -> "volume:${command.amount}"
        DeviceControl.MEDIA_PAUSE -> "media_pause"
        DeviceControl.MEDIA_PLAY -> "media_play"
        DeviceControl.MEDIA_NEXT -> "media_next"
        DeviceControl.MEDIA_PREVIOUS -> "media_previous"
        DeviceControl.TORCH_ON -> "torch_on"
        DeviceControl.TORCH_OFF -> "torch_off"
        else -> "device:${command.control.name}:${command.amount}"
    }
    null -> null
    else -> "other"
}

fun main() {
    data class Counts(var positives: Int = 0, var exact: Int = 0, var negatives: Int = 0,
                      var falseAccept: Int = 0, var wrongPositive: Int = 0, var rejected: Int = 0)
    val results = sortedMapOf<String, Counts>()
    generateSequence(::readLine).forEach { line ->
        val fields = line.split('\t', limit = 3)
        require(fields.size == 3)
        val (engine, expected, text) = fields
        val actual = target(NativeCommandParser.parse(text))
        val count = results.getOrPut(engine) { Counts() }
        if (expected == "-") {
            count.negatives++
            if (actual != null) count.falseAccept++
        } else {
            count.positives++
            when (actual) {
                expected -> count.exact++
                null -> count.rejected++
                else -> count.wrongPositive++
            }
        }
    }
    results.forEach { (engine, c) ->
        println("$engine positives=${c.positives} exact=${c.exact} rejected=${c.rejected} " +
            "wrong_positive=${c.wrongPositive} negatives=${c.negatives} false_accept=${c.falseAccept}")
    }
}
