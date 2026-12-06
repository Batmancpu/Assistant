package com.mangoloads.siri

import android.content.Context
import android.provider.Settings
import android.util.AtomicFile
import java.io.File

/** Cross-process, boot-scoped, revocable wake-start ticket. No recording data. */
internal object WakeRuntimePermit {
    private fun file(c: Context) = AtomicFile(File(c.noBackupFilesDir, "wake-active-permit-v1"))
    private fun boot(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1)
    fun write(c: Context, session: String): Boolean = try {
        require(session.length == 36)
        val b = boot(c)
        require(b >= 0)
        val target = file(c)
        val stream = target.startWrite()
        try { stream.write("$b\n$session".encodeToByteArray()); target.finishWrite(stream) }
        catch (e: Exception) { target.failWrite(stream); throw e }
        true
    } catch (_: Exception) { false }

    fun valid(c: Context, session: String?): Boolean = try {
        if (session == null || session.length != 36) false else {
            val bytes = file(c).openRead().use { it.readNBytes(80) }
            val b = boot(c)
            b >= 0 && bytes.decodeToString() == "$b\n$session"
        }
    } catch (_: Exception) { false }

    fun clear(c: Context) { try { file(c).delete() } catch (_: Exception) {} }
}
