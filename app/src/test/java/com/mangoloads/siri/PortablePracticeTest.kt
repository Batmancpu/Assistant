package com.mangoloads.siri

import java.security.GeneralSecurityException
import org.junit.Assert.*
import org.junit.Test

class PortablePracticeTest {
    @Test fun encryptedFileRoundTripsAndRejectsWrongPassphrase() {
        val profile = PracticeProfile().record(Drill.FILES, true)
        val password = "synthetic fixture password".toCharArray()
        val bytes = PortablePractice.encrypt(profile, password)
        assertEquals(profile, PortablePractice.decrypt(bytes, password))
        assertThrows(GeneralSecurityException::class.java) {
            PortablePractice.decrypt(bytes, "different fixture password".toCharArray())
        }
        assertFalse(PortablePractice.encrypt(profile, password).contentEquals(bytes))
    }

    @Test fun mergesCompatibleLearningWithoutDiscardingExistingCounts() {
        val local = PracticeProfile().record(Drill.FILES, true)
        val imported = PracticeProfile().record(Drill.TIMER, false)
        val merged = PortablePractice.merge(local, imported)
        assertEquals(1, merged.counts[Drill.FILES.ordinal].hits)
        assertEquals(1, merged.counts[Drill.TIMER.ordinal].misses)
        assertEquals(2L, merged.revision)
    }
}
