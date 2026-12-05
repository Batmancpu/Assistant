package com.mangoloads.siri

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Versioned, no-backup, AES-GCM encrypted personal features. Missing/corrupt profiles fail closed. */
internal class PersonalWakeStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "personal-wake-v1.bin"))
    fun load(): PersonalWakeProfile? = try {
        val data = file.openRead().use { it.readNBytes(PersonalWakeProfile.MAX_BYTES + 29) }
        require(data.size in 29..(PersonalWakeProfile.MAX_BYTES + 28))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        cipher.updateAAD(AAD)
        val plain = cipher.doFinal(data, 12, data.size - 12)
        try { PersonalWakeProfile.decode(plain) } finally { plain.fill(0) }
    } catch (_: Exception) { null }

    fun save(profile: PersonalWakeProfile) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(AAD)
        require(cipher.iv.size == 12)
        val plain = profile.encode()
        val data = try { cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
        val stream = file.startWrite()
        try { stream.write(data); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
        check(load()?.use { true } == true)
    }

    fun reset() {
        file.delete()
        check(!file.baseFile.exists())
    }

    private fun key(create: Boolean): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
    companion object {
        private const val ALIAS = "friday-personal-wake-v1"
        private val AAD = ("Friday spectral wake profile v1 16k 320x12 " + WakeThresholds.REVISION).encodeToByteArray()
    }
}
