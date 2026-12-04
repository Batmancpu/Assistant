package com.mangoloads.siri

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal class PracticeVault(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "practice-profile.bin"))
    private val alias = "friday-practice-profile-v1"

    @Synchronized
    fun read(): PracticeProfile {
        val bytes = try { file.openRead().use { it.readNBytes(257) } }
            catch (_: FileNotFoundException) {
                check(!file.baseFile.exists())
                return PracticeProfile()
            }
        return ProfileCodec.open(bytes, key(create = false))
    }

    @Synchronized
    fun record(drill: Drill, match: Boolean): PracticeProfile {
        val revised = read().record(drill, match)
        write(revised)
        return revised
    }

    @Synchronized
    fun mergePortable(profile: PracticeProfile): PracticeProfile {
        val revised = PortablePractice.merge(read(), profile)
        write(revised)
        return revised
    }

    private fun write(revised: PracticeProfile) {
        val bytes = ProfileCodec.seal(revised, key(create = true))
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        check(read() == revised)
    }

    @Synchronized
    fun reset() {
        file.delete()
        check(!file.baseFile.exists())
        androidStore().deleteEntry(alias)
    }

    private fun androidStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        (androidStore().getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUnlockedDeviceRequired(true)
                .build())
            generateKey()
        }
    }
}
