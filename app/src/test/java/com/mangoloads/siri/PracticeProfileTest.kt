package com.mangoloads.siri

import java.security.GeneralSecurityException
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test

class PracticeProfileTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    @Test fun keepsVersionedCountsAndPrefersMissedDrills() {
        val profile = PracticeProfile().record(Drill.ALARM, false).record(Drill.TIMER, true)
        assertEquals(2L, profile.revision)
        assertEquals(Drill.ALARM, profile.recommended())
        assertEquals(profile, ProfileCodec.open(ProfileCodec.seal(profile, key), key))
    }

    @Test fun randomizedEncryptionRejectsTamperingTruncationAndWrongKey() {
        val profile = PracticeProfile()
        val first = ProfileCodec.seal(profile, key)
        assertFalse(first.contentEquals(ProfileCodec.seal(profile, key)))
        val tampered = first.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        assertThrows(GeneralSecurityException::class.java) { ProfileCodec.open(tampered, key) }
        assertThrows(IllegalArgumentException::class.java) { ProfileCodec.open(first.copyOf(12), key) }
        val wrong = SecretKeySpec(ByteArray(32), "AES")
        assertThrows(GeneralSecurityException::class.java) { ProfileCodec.open(first, wrong) }
    }
}
