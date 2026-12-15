package com.mangoloads.siri

import android.content.Context
import java.io.Closeable
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.io.File
import java.util.UUID

/** Why an exclusive capture session requested the shared process-wide microphone authority. */
internal enum class CapturePath { MANUAL_COMMAND, BACKGROUND_WAKE, GUIDED_CHECK, ENROLLMENT, PRACTICE, REVIEW_CANCEL, MODEL_IMPORT, LIFECYCLE_PROBE }
internal data class CaptureReceipt(val sessionId: String, val path: CapturePath)

/** The foreground activity and the isolated wake service share one kernel-enforced lease. */
internal class MicrophoneLease private constructor(
    private val file: RandomAccessFile,
    private val lock: FileLock,
    val receipt: CaptureReceipt
) : Closeable {
    override fun close() {
        try { lock.release() } finally { file.close() }
    }

    companion object {
        fun acquire(context: Context, path: CapturePath): MicrophoneLease? {
            val file = RandomAccessFile(File(context.noBackupFilesDir, "microphone.lock"), "rw")
            return try {
                val lock = file.channel.tryLock()
                if (lock == null) {
                    file.close()
                    null
                } else {
                    MicrophoneLease(file, lock, CaptureReceipt(UUID.randomUUID().toString(), path))
                }
            } catch (_: OverlappingFileLockException) {
                file.close()
                null
            } catch (failure: Exception) {
                file.close()
                throw failure
            }
        }
    }
}
