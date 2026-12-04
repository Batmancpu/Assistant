package com.mangoloads.siri

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-private and model-specific. Missing or incompatible calibration falls back to baseline. */
internal class WakeCalibrationStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "wake-calibration-v1.bin"))

    fun threshold(): Float = try {
        val data = file.openRead().use { it.readNBytes(34) }
        check(data.size == 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        cipher.updateAAD(aad)
        val value = ByteBuffer.wrap(cipher.doFinal(data, 12, 20)).float
        value.takeIf { it in WakeThresholds.candidates } ?: WakeThresholds.BASELINE
    } catch (_: Exception) { WakeThresholds.BASELINE }

    fun save(threshold: Float) {
        require(threshold in WakeThresholds.candidates && threshold != WakeThresholds.BASELINE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(aad)
        val result = cipher.iv + cipher.doFinal(ByteBuffer.allocate(4).putFloat(threshold).array())
        val stream = file.startWrite()
        try { stream.write(result); file.finishWrite(stream) }
        catch (failure: Exception) { file.failWrite(stream); throw failure }
        check(this.threshold() == threshold)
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
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    companion object {
        private const val ALIAS = "friday-wake-calibration-v1"
        private val aad = ("Friday wake threshold v1 " + WakeThresholds.REVISION).encodeToByteArray()
    }
}
