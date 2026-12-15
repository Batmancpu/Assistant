package com.mangoloads.siri

import android.content.Context
import java.io.Closeable
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.io.File
import java.util.UUID
import android.os.SystemClock
import android.provider.Settings
import java.util.concurrent.atomic.AtomicBoolean

/** Why an exclusive capture session requested the shared process-wide microphone authority. */
internal enum class CapturePath { MANUAL_COMMAND, BACKGROUND_WAKE, GUIDED_CHECK, ENROLLMENT, PRACTICE, REVIEW_CANCEL, MODEL_IMPORT }
internal data class CaptureReceipt(
    val sessionId: String,
    val generation: Long,
    val bootCount: Int,
    val startedElapsedMs: Long,
    val path: CapturePath
)

/** Small, content-free record shared through the file protected by the kernel lease. */
internal object CaptureSessionRecord {
    fun encode(receipt: CaptureReceipt): ByteArray =
        "v1|${receipt.bootCount}|${receipt.generation}|${receipt.startedElapsedMs}|${receipt.path.name}|${receipt.sessionId}"
            .encodeToByteArray()

    fun decode(bytes: ByteArray): CaptureReceipt? {
        return try {
            if (bytes.size !in 1..256) return null
            val fields = bytes.decodeToString().split('|')
            if (fields.size != 6 || fields[0] != "v1") return null
            val boot = fields[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val generation = fields[2].toLongOrNull()?.takeIf { it > 0 } ?: return null
            val started = fields[3].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            val path = CapturePath.entries.firstOrNull { it.name == fields[4] } ?: return null
            val id = fields[5].takeIf { it.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) } ?: return null
            CaptureReceipt(id, generation, boot, started, path)
        } catch (_: RuntimeException) { null }
    }

    fun nextGeneration(previous: CaptureReceipt?, bootCount: Int): Long =
        if (previous?.bootCount == bootCount) previous.generation + 1 else 1L
}

/** The foreground activity and the isolated wake service share one kernel-enforced lease. */
internal class MicrophoneLease private constructor(
    private val context: Context,
    private val file: RandomAccessFile,
    private val lock: FileLock,
    val receipt: CaptureReceipt
) : Closeable {
    private val closed = AtomicBoolean(false)

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            if (lock.isValid && currentRecord() == receipt &&
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) == receipt.bootCount) {
                file.setLength(0L)
                file.fd.sync()
            }
        } finally {
            try { lock.release() } finally { file.close() }
        }
    }

    /** Fast check safe on the audio-frame path; the kernel lock prevents record replacement. */
    fun isCurrent(): Boolean = !closed.get() && lock.isValid

    /** Strong check for a handover or other authority boundary. */
    fun receiptCurrent(): Boolean = try {
        isCurrent() && currentRecord() == receipt &&
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) == receipt.bootCount
    } catch (_: Exception) { false }

    private fun currentRecord(): CaptureReceipt? {
        val length = file.length()
        if (length !in 1..256) return null
        val bytes = ByteArray(length.toInt())
        file.seek(0L)
        file.readFully(bytes)
        return CaptureSessionRecord.decode(bytes)
    }

    companion object {
        /** Non-blocking availability probe for lifecycle code; it does not create a capture session. */
        fun available(context: Context): Boolean {
            val file = try { RandomAccessFile(File(context.noBackupFilesDir, "microphone.lock"), "rw") }
                catch (_: Exception) { return false }
            return try {
                val lock = file.channel.tryLock() ?: return false
                try { true } finally { lock.release() }
            } catch (_: OverlappingFileLockException) {
                false
            } catch (_: Exception) {
                false
            } finally {
                try { file.close() } catch (_: Exception) { }
            }
        }

        fun acquire(context: Context, path: CapturePath): MicrophoneLease? {
            val file = RandomAccessFile(File(context.noBackupFilesDir, "microphone.lock"), "rw")
            return try {
                val lock = file.channel.tryLock()
                if (lock == null) {
                    file.close()
                    null
                } else {
                    try {
                        val bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
                        check(bootCount >= 0) { "Boot count unavailable" }
                        val previous = readRecord(file)
                        val generation = CaptureSessionRecord.nextGeneration(previous, bootCount)
                        check(generation > 0)
                        val receipt = CaptureReceipt(UUID.randomUUID().toString(), generation, bootCount,
                            SystemClock.elapsedRealtime(), path)
                        file.setLength(0L)
                        file.write(CaptureSessionRecord.encode(receipt))
                        file.fd.sync()
                        MicrophoneLease(context, file, lock, receipt)
                    } catch (failure: Exception) {
                        try { lock.release() } finally { file.close() }
                        throw failure
                    }
                }
            } catch (_: OverlappingFileLockException) {
                file.close()
                null
            } catch (failure: Exception) {
                file.close()
                throw failure
            }
        }

        private fun readRecord(file: RandomAccessFile): CaptureReceipt? = try {
            val length = file.length()
            if (length !in 1..256) null else ByteArray(length.toInt()).also {
                file.seek(0L)
                file.readFully(it)
            }.let(CaptureSessionRecord::decode)
        } catch (_: Exception) { null }
    }
}
