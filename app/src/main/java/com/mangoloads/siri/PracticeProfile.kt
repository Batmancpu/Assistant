package com.mangoloads.siri

import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal enum class Drill(val prompt: String, val command: NativeCommand) {
    FILES("open files", NativeCommand.Launch("files")),
    BATTERY("open battery settings", NativeCommand.OpenSettings(SettingsPage.BATTERY)),
    TIMER("set a timer for five minutes", NativeCommand.Timer(300)),
    ALARM("set an alarm for seven AM", NativeCommand.Alarm(7, 0))
}

internal data class PracticeCount(val hits: Int = 0, val misses: Int = 0)

internal data class PracticeProfile(
    val revision: Long = 0,
    val counts: List<PracticeCount> = Drill.entries.map { PracticeCount() }
) {
    fun recommended(): Drill = Drill.entries.maxWith(
        compareBy<Drill> { counts[it.ordinal].misses }
            .thenBy { -counts[it.ordinal].hits }
    )

    fun record(drill: Drill, match: Boolean): PracticeProfile {
        val updated = counts.toMutableList()
        val old = counts[drill.ordinal]
        updated[drill.ordinal] = if (match) old.copy(hits = (old.hits + 1).coerceAtMost(MAX_COUNT))
            else old.copy(misses = (old.misses + 1).coerceAtMost(MAX_COUNT))
        return copy(revision = Math.addExact(revision, 1), counts = updated.toList())
    }

    companion object { const val MAX_COUNT = 10_000 }
}

internal object ProfileCodec {
    private val aad = "Friday practice profile".encodeToByteArray()
    private const val IV_SIZE = 12
    private const val SCHEMA = 1
    private val payloadSize = 4 + 8 + 8 * Drill.entries.size

    fun seal(profile: PracticeProfile, key: SecretKey): ByteArray {
        val payload = ByteBuffer.allocate(payloadSize).putInt(SCHEMA).putLong(profile.revision)
        profile.counts.forEach { payload.putInt(it.hits).putInt(it.misses) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad)
        check(cipher.iv.size == IV_SIZE)
        return cipher.iv + cipher.doFinal(payload.array())
    }

    fun open(bytes: ByteArray, key: SecretKey): PracticeProfile {
        require(bytes.size == IV_SIZE + payloadSize + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOf(IV_SIZE)))
        cipher.updateAAD(aad)
        val payload = ByteBuffer.wrap(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE))
        require(payload.int == SCHEMA)
        val revision = payload.long
        require(revision >= 0)
        val counts = Drill.entries.map {
            val hits = payload.int
            val misses = payload.int
            require(hits in 0..PracticeProfile.MAX_COUNT && misses in 0..PracticeProfile.MAX_COUNT)
            PracticeCount(hits, misses)
        }
        return PracticeProfile(revision, counts)
    }
}
