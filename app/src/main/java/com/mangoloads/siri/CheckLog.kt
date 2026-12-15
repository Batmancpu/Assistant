package com.mangoloads.siri

import java.security.MessageDigest

/** Stable local diagnostic codes. Text from prompts, recognition and system errors is never stored. */
internal enum class CheckEvent(val code: Int) {
    OTHER(0), OPEN(1), PAUSE(2), RESUME(3), STEP(4), PERMISSION(5), MODEL(6),
    SAMPLE(7), CAPTURE(8), SIGNAL(9), WAKE(10), SPEECH(11), ACTION(12),
    EXPORT(13), ERROR(14), COMPLETE(15)
}

internal data class CheckLogEntry(
    val elapsedMs: Long,
    val stage: Int,
    val event: CheckEvent,
    val a: Long = 0,
    val b: Long = 0,
    val c: Long = 0,
    val d: Long = 0
)

internal object CheckLogFormat {
    const val SCHEMA = 2
    const val MAX_BYTES = 48_000

    fun encode(entry: CheckLogEntry): String = listOf(
        SCHEMA, entry.elapsedMs.coerceAtLeast(0), entry.stage.coerceIn(0, 10),
        entry.event.code, entry.a, entry.b, entry.c, entry.d
    ).joinToString("|") + "\n"

    fun sanitize(history: String): String {
        if (history.length > MAX_BYTES) return ""
        return history.lineSequence().mapNotNull { line ->
            val fields = line.split('|')
            if (fields.size != 8 || fields[0].toIntOrNull() != SCHEMA) return@mapNotNull null
            val values = fields.drop(1).map { it.toLongOrNull() ?: return@mapNotNull null }
            if (values[0] < 0 || values[1] !in 0..10) return@mapNotNull null
            val event = CheckEvent.entries.firstOrNull { it.code.toLong() == values[2] } ?: return@mapNotNull null
            val entry = CheckLogEntry(values[0], values[1].toInt(), event, values[3], values[4], values[5], values[6])
            encode(entry).trimEnd()
        }.joinToString("\n").let { if (it.isEmpty()) "" else "$it\n" }
    }

    fun append(history: String, entry: CheckLogEntry): String {
        val safe = sanitize(history)
        val line = encode(entry)
        var result = safe + line
        while (result.toByteArray(Charsets.US_ASCII).size > MAX_BYTES) {
            val cut = result.indexOf('\n')
            if (cut < 0) return ""
            result = result.substring(cut + 1)
        }
        return result
    }
}

internal object CheckReportFormat {
    const val MAX_BYTES = CheckLogFormat.MAX_BYTES + 8_000

    fun create(body: String): String {
        val normalized=if(body.endsWith('\n')) body else "$body\n"
        val bytes=normalized.toByteArray(Charsets.UTF_8)
        require(bytes.size<=MAX_BYTES)
        val digest=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return "${normalized}reportBytes=${bytes.size}\nsha256=$digest"
    }

    fun verifies(report: String): Boolean {
        return try {
        if(report.toByteArray(Charsets.UTF_8).size>MAX_BYTES+128) return false
        val marker="\nreportBytes="
        val start=report.lastIndexOf(marker)
        if(start<0) return false
        val body=report.substring(0,start+1)
        val footer=report.substring(start+1).lineSequence().toList()
        val size=footer.getOrNull(0)?.removePrefix("reportBytes=")?.toIntOrNull() ?: return false
        val expected=footer.getOrNull(1)?.removePrefix("sha256=")?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return false
        val bytes=body.toByteArray(Charsets.UTF_8)
        val actual=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        size==bytes.size && expected==actual && footer.size==2
        } catch (_: Exception) { false }
    }
}

/** Reduces legacy diagnostic strings to a fixed event and bounded numeric fields before persistence. */
internal object CheckLogPolicy {
    private fun number(line: String, key: String, fallback: Long = 0) =
        Regex("(?:^|\\s)${Regex.escape(key)}=(-?\\d+)(?:\\s|$)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: fallback

    private fun bit(line: String, key: String) = when {
        Regex("(?:^|\\s)${Regex.escape(key)}=true(?:\\s|$)").containsMatchIn(line) -> 1L
        else -> 0L
    }

    fun reduce(line: String, stage: Int, elapsedMs: Long): CheckLogEntry {
        val s = stage.coerceIn(0, 10)
        val event = when {
            line == "opened" || line == "quick opened" -> CheckEvent.OPEN
            line.startsWith("paused ") -> CheckEvent.PAUSE
            line.startsWith("resume ") -> CheckEvent.RESUME
            line == "back" || line == "skip" || line == "continue" || line == "user=worked" || line == "user=problem" -> CheckEvent.STEP
            line.startsWith("request=") && line.contains(" state=") -> CheckEvent.ACTION
            line.startsWith("request=") -> CheckEvent.PERMISSION
            line.startsWith("wakeStartRequested=") || line.startsWith("direct=") -> CheckEvent.STEP
            line.startsWith("roundTrip=") -> CheckEvent.COMPLETE
            line.startsWith("begin stage=") -> CheckEvent.CAPTURE
            line.startsWith("end ") -> CheckEvent.COMPLETE
            line.startsWith("sample=") -> CheckEvent.SAMPLE
            line.startsWith("speech ") || line.startsWith("wake ") -> CheckEvent.MODEL
            line.startsWith("synthetic=") || line.contains(" synthetic=") -> CheckEvent.MODEL
            line.startsWith("setupMs=") -> CheckEvent.MODEL
            line.startsWith("micMs=") -> CheckEvent.CAPTURE
            line.startsWith("captureMs=") -> CheckEvent.SIGNAL
            line.startsWith("hitMs") -> CheckEvent.WAKE
            line.startsWith("firstTextMs=") -> CheckEvent.SPEECH
            line.startsWith("action=") || line.startsWith("request=") -> CheckEvent.ACTION
            line.startsWith("interrupted=") || line == "nativeError" || line.contains(" unavailable") ||
                line.contains(" busy") || line.contains("silenced") || line.contains("readError=") -> CheckEvent.ERROR
            line == "manual entry" -> CheckEvent.CAPTURE
            line == "early" -> CheckEvent.STEP
            else -> CheckEvent.OTHER
        }
        val a: Long
        val b: Long
        val c: Long
        val d: Long
        when (event) {
            CheckEvent.SAMPLE -> { a = number(line, "sample"); b = 0; c = 0; d = 0 }
            CheckEvent.MODEL -> { a = if (line.startsWith("wake")) 1 else 0; b = bit(line, "present"); c = bit(line, "verified"); d = number(line, "verifyMs") }
            CheckEvent.CAPTURE -> { a = number(line, "leaseMs"); b = number(line, "micMs"); c = number(line, "bufferFrames"); d = number(line, "hz") }
            CheckEvent.SIGNAL -> { a = number(line, "captureMs"); b = number(line, "peak"); c = number(line, "empty"); d = number(line, "partial") }
            CheckEvent.WAKE -> { a = line.substringAfter('=', "").split(',').count { it.trim().toLongOrNull()?.let { n -> n >= 0 } == true }.toLong(); b = number(line, "personalMs", -1); c = 0; d = 0 }
            CheckEvent.SPEECH -> { a = number(line, "firstTextMs", -1); b = number(line, "firstIntentMs", -1); c = number(line, "endpointMs", -1); d = bit(line, "intentMatch") }
            CheckEvent.COMPLETE -> { a = number(line, "elapsedMs", number(line,"ms")); b = number(line, "workerCpuMs"); c = number(line, "pssKiB"); d = number(line, "nativeBytes") }
            CheckEvent.STEP -> { a = when {
                line == "user=worked" -> 1; line == "user=problem" -> 2; line == "skip" -> 3; line == "back" -> 4; line == "early" -> 5
                line.startsWith("wakeStartRequested=") -> 6; line.startsWith("direct=") -> 7; else -> 0
            }; b = if (line.endsWith("=true")) 1 else 0; c = 0; d = 0 }
            CheckEvent.PERMISSION -> { a = FridayCapability.entries.indexOfFirst { line.removePrefix("request=").startsWith(it.name) }.toLong().coerceAtLeast(-1); b = 0; c = 0; d = 0 }
            CheckEvent.ACTION -> { a = number(line, "ms"); b = Regex("state=([A-Z_]+)").find(line)?.groupValues?.get(1)?.let { v -> DeviceActionState.entries.indexOfFirst { it.name == v }.toLong() } ?: -1; c = 0; d = 0 }
            else -> { a = 0; b = 0; c = 0; d = 0 }
        }
        return CheckLogEntry(elapsedMs, s, event, a, b, c, d)
    }
}
