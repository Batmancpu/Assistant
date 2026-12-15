package com.mangoloads.siri

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** No caller-supplied strings, identities, speech, paths, or exceptions enter this journal. */
internal enum class TraceSource { APP, SETUP, MANUAL, NATIVE, WAKE, TRAINING, ACTION, POWER }
internal enum class TraceEvent(val fields: String) {
    KEYBOARD_RELEASE("ack,ms"), OPEN(""), RESUME(""), PAUSE(""), DESTROY(""), SCREEN_OFF(""),
    SETUP("step,assistantActive,micGranted,modelsReady"), ROLE_ROUTE("route"), ROLE_RETURN("roleHeld,active"),
    PERMISSION_REQUEST("requestCode,count"), PERMISSION_RETURN("requestCode,matched,granted"),
    START(""), START_BLOCKED("visible,enabled,thermalLimited,busy,micGranted"),
    STOP_REQUEST(""), SERVICE_START(""), STOP_REASON("code"), THERMAL("status"), LEASE("acquired"), MODEL_CHECK("passed"),
    MODEL_VERIFY_TIME("asrMs,wakeMs,passed"), MODEL_INIT("constructionMs"), ACOUSTIC_CONTROL_TIME("ms,passed"), RECORDER_START("ms"), FIRST_FRAME("sinceStartMs,samples"), MODEL_INSTALL("finished,passed"),
    MIC_READY("bufferBytes,source,silenced"), MIC_SILENCED(""), AUDIO_MODE("mode"),
    AUDIO_READ_ERROR("code"), AUDIO_SUMMARY("samples,nonQuietFrames,peakPermille,partialReads,emptyReads"),
    ACOUSTIC_CONTROL("loaded,asrTested,asrPassed,detectors,hitMask"), SIGNAL("samples,rmsPermille,dcPermille,zeroPermille,clipPermille,crossingPermille"),
    ENDPOINT("nativeEndpoint,quietMs,stableMs,hasText,hasCandidate,decision"),
    ASR_SUMMARY("decodedSteps,nonEmptyResults,resultChanges"), KWS_SUMMARY("decodedSteps,nonEmptyLabels,hits"),
    WAKE_HIT("retainedSamples"), WAKE_STATE("state,detections,previews,losses,queueMs,frames,nonQuietFrames,requests"),
    HANDOVER("retainedSamples,queueFrames,initMs"), FINAL("hasText,parsed,stable,fullWake"),
    QUEUE_SUMMARY("frames,maxAgeMs,overflow"), FINISH("reason,samples,modelConstructionMs,decodeMs,pssKiB"), ERROR("category,stage"),
    TRAIN_START("liveCheck,thresholdHundredths"), TRAIN_SAMPLE("attempt,positive,wakeHit,asrMatch,quality,accepted,candidateHitMask"),
    TRAIN_FINISH("attempts,collected,wakeHits,misses,frames,quietFrames,completed"),
    ACTION_REQUEST(""), ACTION_AUTH("accepted"), ACTION_RESULT("outcome"), ACTION_BLOCK("reason"), POWER("enabled,persisted"),
    ASSISTANT_SHOW("systemGesture"), ASSISTANT_LAUNCH("accepted"), ASSISTANT_FOCUS("fresh")
}
internal object TraceFormat {
    const val MAX_BYTES = 65_536
    fun line(elapsed: Long, source: TraceSource, event: TraceEvent, vararg values: Long): String {
        val names = if (event.fields.isEmpty()) emptyList() else event.fields.split(',')
        require(values.size == names.size)
        return elapsed.coerceAtLeast(0).toString() + " " + source.name + " " + event.name +
            names.zip(values.toList()).joinToString("") { (name, value) -> " $name=$value" } + "\n"
    }
    fun sanitized(history: String): String = history.lineSequence().filter { line ->
        val parts = line.split(' ')
        if (parts.size < 3 || parts[0].toLongOrNull()?.let { it >= 0 } != true) false
        else {
            val source = TraceSource.entries.firstOrNull { it.name == parts[1] }
            val event = TraceEvent.entries.firstOrNull { it.name == parts[2] }
            if (source == null || event == null) false else {
                val names = if (event.fields.isEmpty()) emptyList() else event.fields.split(',')
                parts.size == names.size + 3 && names.indices.all { i ->
                    val pair = parts[i + 3].split('=', limit = 2)
                    pair.size == 2 && pair[0] == names[i] && pair[1].toLongOrNull() != null
                }
            }
        }
    }.joinToString("\n")
    fun retain(old: String, next: String): String {
        val joined = old + next
        if (joined.length <= MAX_BYTES) return joined
        val cut = joined.indexOf('\n', joined.length - MAX_BYTES / 2)
        return if (cut < 0) next.takeLast(MAX_BYTES / 2) else joined.substring(cut + 1)
    }
}
internal fun Boolean.bit(): Long = if (this) 1L else 0L

/** Bounded asynchronous app-only history. Cross-process file locking, no raw logcat. */
internal object FridayTrace {
    private val dropped = AtomicLong()
    private val io = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue<Runnable>(128),
        { task -> Thread(task, "friday-diagnostics").apply { isDaemon = true } },
        { _, _ -> throw java.util.concurrent.RejectedExecutionException() })
    private fun <T> locked(context: Context, block: (File) -> T): T {
        val dir = File(context.noBackupFilesDir, "diagnostics-v1")
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
        return RandomAccessFile(File(dir, "journal.lock"), "rw").use { lockFile ->
            lockFile.channel.lock().use { block(File(dir, "journal.txt")) }
        }
    }
    fun event(context: Context, source: TraceSource, event: TraceEvent, vararg values: Long) {
        val line = try { TraceFormat.line(SystemClock.elapsedRealtime(), source, event, *values) }
            catch (_: Exception) { dropped.incrementAndGet(); return }
        val app = context.applicationContext
        try { io.execute {
            try {
                locked(app) { file ->
                    if (file.length() + line.length > TraceFormat.MAX_BYTES) {
                        val old = if (file.length() <= TraceFormat.MAX_BYTES) file.readText() else ""
                        val atomic = android.util.AtomicFile(file)
                        val stream = atomic.startWrite()
                        try { stream.write(TraceFormat.retain(old, line).toByteArray(Charsets.US_ASCII)); atomic.finishWrite(stream) }
                        catch (e: Exception) { atomic.failWrite(stream); throw e }
                    } else file.appendText(line, Charsets.US_ASCII)
                }
            } catch (_: Exception) { dropped.incrementAndGet() }
        } } catch (_: java.util.concurrent.RejectedExecutionException) { dropped.incrementAndGet() }
    }
    fun exception(context: Context, source: TraceSource, error: Throwable, stage: Long) {
        val category = when (error) {
            is SecurityException -> 1L
            is IllegalStateException -> 2L
            is IllegalArgumentException -> 3L
            is java.io.IOException -> 4L
            is LinkageError -> 5L
            is InterruptedException -> 6L
            else -> 7L
        }
        event(context, source, TraceEvent.ERROR, category, stage)
    }
    /** Explicit deletion for the user's local, bounded diagnostic history. */
    fun clear(context: Context, complete: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        val clear = Runnable {
            val ok = try {
                locked(app) { file ->
                    android.util.AtomicFile(file).delete()
                    check(!file.exists() && !File(file.path + ".bak").exists()) {
                        "diagnostic journal or recovery backup remains"
                    }
                }
                dropped.set(0)
                true
            } catch (_: Exception) { false }
            complete(ok)
        }
        try { io.execute(clear) }
        catch (_: java.util.concurrent.RejectedExecutionException) { Thread(clear, "friday-diagnostic-delete").start() }
    }
    /** Explicit export only. Read on a separate short-lived worker if writer is saturated. */
    fun export(context: Context, result: (String) -> Unit) {
        val app = context.applicationContext
        val read = Runnable {
            val history = try {
                locked(app) { file ->
                    if (!file.exists()) "No events recorded yet."
                    else if (file.length() <= TraceFormat.MAX_BYTES) TraceFormat.sanitized(file.readText(Charsets.US_ASCII))
                    else "Journal exceeded bound; unavailable."
                }
            } catch (_: Exception) { "Journal unavailable." }
            val exitHistory = try {
                app.getSystemService(android.app.ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 8)
                    ?.joinToString("\n") { exit -> "reason=${exit.reason} status=${exit.status} importance=${exit.importance} pssKiB=${exit.pss} rssKiB=${exit.rss} ageMs=${(System.currentTimeMillis() - exit.timestamp).coerceAtLeast(0)}" }
                    ?: "Unavailable"
            } catch (_: Exception) { "Unavailable" }
            result("Friday event history v1 (elapsed ms since boot; may reset on reboot)\n" +
                "Only technical categories and counts. Dropped events in exporting process: ${dropped.get()}\n" +
                history + "\n\nRecent Android process exits (app only; no trace files or descriptions)\n" + exitHistory)
        }
        // Submit behind already queued events; never silently drop an export.
        try {
            io.execute { read.run() }
        } catch (_: java.util.concurrent.RejectedExecutionException) { Thread(read, "friday-diagnostic-export").start() }
    }
}
