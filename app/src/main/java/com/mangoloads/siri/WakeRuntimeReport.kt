package com.mangoloads.siri

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File

/** Optional content-free lifecycle information written only on state changes. */
internal class WakeRuntimeReport(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "wake-runtime.txt"))
    var detections = 0
    var previews = 0
    var discontinuities = 0
    var estimatedQueueMillis = 0L
    var frames = 0L
    var nonQuietFrames = 0L
    var actionRequests = 0L
    var personalProfile = false
    var personalDetections = 0L
    var micYields = 0L
    var micResumes = 0L

    private var lastTraceState: WakeTrialState? = null
    private var lastTraceAt = 0L
    fun write(state: WakeTrialState) {
        val now = SystemClock.elapsedRealtime()
        if (state != WakeTrialState.LISTENING || lastTraceState != state || now - lastTraceAt >= 60_000L) {
            FridayTrace.event(context, TraceSource.WAKE, TraceEvent.WAKE_STATE, state.ordinal.toLong(), detections.toLong(), previews.toLong(), discontinuities.toLong(), estimatedQueueMillis, frames, nonQuietFrames, actionRequests)
            lastTraceState = state
            lastTraceAt = now
        }
        val fields = """${state.name}
${SystemClock.elapsedRealtime()}
$detections
$previews
$discontinuities
$estimatedQueueMillis
$frames
$nonQuietFrames
$actionRequests
${if (personalProfile) 1 else 0}
$personalDetections
$micYields
$micResumes
${android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)}
"""
        try {
            val stream = file.startWrite()
            try { stream.write(fields.toByteArray()); file.finishWrite(stream) }
            catch (failure: Exception) { file.failWrite(stream); throw failure }
        } catch (_: Exception) {
            // Failure to save diagnostics cannot keep capture active.
        }
    }

    fun readSummary(): String {
        return try {
            val lines = file.openRead().use { it.readNBytes(256).decodeToString().trim().split('\n') }
            require(lines.size in setOf(6, 9, 11, 13, 14))
            val state = WakeTrialState.valueOf(lines[0])
            val time = lines[1].toLong()
            val now = SystemClock.elapsedRealtime()
            val boot = android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
            val priorBoot = lines.size == 14 && lines.last().toInt() != boot
            val age = if (priorBoot || time !in 0..now) "earlier boot" else "${(now - time) / 1000}s ago"
            val counts = (if (lines.size == 14) lines.dropLast(1) else lines).drop(2).map { it.toLong().also { n -> require(n >= 0) } }
            "Wake service currently running: ${WakeLifecycle.running(context)}; last recorded event: ${state.label} ($age); detections ${counts[0]}; accepted previews ${counts[1]}; " +
                "continuity losses ${counts[2]}; queued audio estimate ${counts[3]} ms" +
                (if (counts.size >= 7) "; audio frames ${counts[4]}; non-quiet frames ${counts[5]}; action requests ${counts[6]}" else "") +
                (if (counts.size >= 9) "; personal profile ${counts[7] == 1L}; personal detections ${counts[8]}" else "") +
                if (counts.size == 11) "; microphone yields ${counts[9]}; resumes ${counts[10]}" else ""
        } catch (_: Exception) {
            "Wake trial last event unavailable"
        }
    }

    fun readSnapshot(): WakeRuntimeSnapshot? = try {
        val lines = file.openRead().use { it.readNBytes(256).decodeToString().trim().split('\n') }
        require(lines.size in setOf(6, 9, 11, 13, 14))
        val recordedAt = lines[1].toLong()
        val now = SystemClock.elapsedRealtime()
        val validTime = recordedAt in 0..now
        val boot = android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
        val bootMatches = lines.size != 14 || lines.last().toInt() == boot
        WakeRuntimeSnapshot(
            state = WakeTrialState.valueOf(lines[0]),
            ageMillis = if (validTime) now - recordedAt else -1L,
            bootMatches = bootMatches
        )
    } catch (_: Exception) { null }
}

internal data class WakeRuntimeSnapshot(val state: WakeTrialState, val ageMillis: Long, val bootMatches: Boolean)

internal enum class WakeReadinessStatus { READY, PREPARING, WAITING_FOR_MICROPHONE, PROCESSING, PAUSED, UNAVAILABLE, STALE }

/** Only a fresh service report plus a live service can support a ready indication. */
internal object WakeReadiness {
    fun status(snapshot: WakeRuntimeSnapshot?, serviceRunning: Boolean): WakeReadinessStatus {
        if (!serviceRunning) return WakeReadinessStatus.UNAVAILABLE
        snapshot ?: return WakeReadinessStatus.STALE
        if (!snapshot.bootMatches || snapshot.ageMillis !in 0..65_000L) return WakeReadinessStatus.STALE
        return when (snapshot.state) {
            WakeTrialState.LISTENING -> WakeReadinessStatus.READY
            WakeTrialState.PREPARING, WakeTrialState.RECOVERING -> WakeReadinessStatus.PREPARING
            WakeTrialState.BUSY -> WakeReadinessStatus.WAITING_FOR_MICROPHONE
            WakeTrialState.LIMITED -> WakeReadinessStatus.PAUSED
            WakeTrialState.DETECTED, WakeTrialState.PREVIEW, WakeTrialState.ACTION_REQUESTED,
            WakeTrialState.REJECTED -> WakeReadinessStatus.PROCESSING
            WakeTrialState.LOST, WakeTrialState.STOPPED -> WakeReadinessStatus.UNAVAILABLE
        }
    }
}

internal enum class WakeTrialState(val label: String) {
    RECOVERING("recreating disconnected microphone"), PREPARING("preparing microphone"), LISTENING("KWS capture started"), DETECTED("wake detected"),
    PREVIEW("command preview validated"), ACTION_REQUESTED("bounded action requested"), REJECTED("command preview rejected"),
    BUSY("microphone unavailable"), LIMITED("thermal or memory pressure"), LOST("audio continuity lost"), STOPPED("stopped")
}

internal object WakeTail {
    /**
     * A KWS trial preserves the last-token onset in the audio. Strip known wake residue
     * from the transcript only after a real detector hit, and only for preview.
     */
    fun command(raw: String): String {
        var value = raw.trim()
        for (phrase in listOf("hey friday", "friday", "day")) {
            if (value.startsWith(phrase, ignoreCase = true) && value.getOrNull(phrase.length)?.let {
                    it.isWhitespace() || it in ",.!?"
                } == true) {
                value = value.substring(phrase.length).trimStart(' ', ',', '.', '!', '?')
                break
            }
        }
        return value
    }
}
