package com.mangoloads.siri

import android.content.Context
import java.io.Closeable
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.io.File

/** The foreground activity and the isolated wake service share one kernel-enforced lease. */
internal class MicrophoneLease private constructor(
    private val file: RandomAccessFile,
    private val lock: FileLock
) : Closeable {
    override fun close() {
        try { lock.release() } finally { file.close() }
    }

    companion object {
        fun acquire(context: Context): MicrophoneLease? {
            val file = RandomAccessFile(File(context.noBackupFilesDir, "microphone.lock"), "rw")
            return try {
                val lock = file.channel.tryLock()
                if (lock == null) {
                    file.close()
                    null
                } else {
                    MicrophoneLease(file, lock)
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
