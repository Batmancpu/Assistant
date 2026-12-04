package com.mangoloads.siri

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Portable data intentionally excludes any model-specific threshold or private text. */
internal object PortablePractice {
    private val magic = "FRP1".encodeToByteArray()
    private const val SALT_LENGTH = 16
    private const val ROUNDS = 210_000

    fun encrypt(profile: PracticeProfile, password: CharArray): ByteArray {
        val salt = ByteArray(SALT_LENGTH).also(SecureRandom()::nextBytes)
        return magic + salt + ProfileCodec.seal(profile, derive(password, salt))
    }

    fun decrypt(file: ByteArray, password: CharArray): PracticeProfile {
        require(file.size in 32..256 && file.copyOfRange(0, magic.size).contentEquals(magic))
        val offset = magic.size + SALT_LENGTH
        val salt = file.copyOfRange(magic.size, offset)
        return ProfileCodec.open(file.copyOfRange(offset, file.size), derive(password, salt))
    }

    fun merge(local: PracticeProfile, incoming: PracticeProfile): PracticeProfile {
        val counts = local.counts.zip(incoming.counts).map { (a, b) ->
            PracticeCount(maxOf(a.hits, b.hits), maxOf(a.misses, b.misses))
        }
        return PracticeProfile(Math.addExact(maxOf(local.revision, incoming.revision), 1), counts)
    }

    private fun derive(password: CharArray, salt: ByteArray): SecretKeySpec {
        require(password.size in 12..128)
        val spec = PBEKeySpec(password, salt, ROUNDS, 256)
        try {
            val secret = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return try { SecretKeySpec(secret, "AES") } finally { secret.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }
}
