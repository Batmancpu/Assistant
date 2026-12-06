package com.mangoloads.siri

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelVaultTest {
    @get:Rule val folder = TemporaryFolder()
    private val metadata = "schema=1\n".toByteArray()
    private val model = byteArrayOf(0, 1, 2, 3)
    private val entries = mapOf("model.properties" to metadata, "encoder.onnx" to model)
    private fun vault(): ModelVault {
        val hash = MessageDigest.getInstance("SHA-256").digest(model).joinToString("") { "%02x".format(it) }
        return ModelVault(folder.root, "test-revision", metadata, mapOf("encoder.onnx" to hash))
    }

    private fun archive(files: Map<String, ByteArray>) = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { zip ->
            for ((name, data) in files) {
                val crc = CRC32().apply { update(data) }
                zip.putNextEntry(ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    this.crc = crc.value
                })
                zip.write(data)
                zip.closeEntry()
            }
        }
    }.toByteArray().inputStream()

    @Test fun commitsOnlyAfterSmokeTestAndReusesInstalledRevision() {
        val vault = vault()
        assertNull(vault.installed())
        val first = vault.install(archive(entries)) { staged ->
            assertNull(vault.installed())
            assertArrayEquals(model, File(staged, "encoder.onnx").readBytes())
        }
        assertEquals(first, vault().installed())
        assertEquals(first, vault().install(byteArrayOf().inputStream()) { fail("Should reuse installed weights") })
    }

    @Test fun rejectsWrongSchemaTamperingMissingFilesAndPaths() {
        for (candidate in listOf(
            entries + ("model.properties" to "schema=2\n".toByteArray()),
            entries + ("encoder.onnx" to byteArrayOf(9)),
            entries - "encoder.onnx",
            entries + ("../encoder.onnx" to model)
        )) {
            val vault = vault()
            assertThrows(IllegalArgumentException::class.java) { vault.install(archive(candidate)) { fail("Invalid pack") } }
            assertNull(vault.installed())
        }
    }

    @Test fun detectsChangedInstalledPayloadBeforeEngineUseAndSupportsRecovery() {
        val vault = vault()
        val installed = vault.install(archive(entries)) {}
        assertTrue(vault.verify(installed))
        File(installed, "encoder.onnx").writeBytes(byteArrayOf(5))
        assertFalse(vault.verify(installed))
        assertTrue(vault.reset())
        assertNull(vault.installed())
        assertTrue(vault.verify(vault.install(archive(entries)) {}))
    }

    @Test fun repairsCorruptPresentModelAndCancelsWithoutDestroyingPrevious() {
        val vault = vault()
        val installed = vault.install(archive(entries)) {}
        File(installed, "encoder.onnx").writeBytes(byteArrayOf(7))
        assertFalse(vault.verify(installed))
        assertThrows(IllegalStateException::class.java) {
            vault.installWhile(archive(entries), { false }) { fail("Cancelled") }
        }
        assertArrayEquals(byteArrayOf(7), File(installed, "encoder.onnx").readBytes())
        assertTrue(vault.verify(vault.install(archive(entries)) {}))
        val backup = File(folder.root, ".previous-test-revision")
        assertTrue(installed.renameTo(backup))
        assertEquals(installed, vault.install(archive(entries)) { fail("Recovered verified model should be reused") })
        assertFalse(backup.exists())
    }

    @Test fun failedSmokeTestLeavesNoInstalledRevisionAndAllowsRetry() {
        val vault = vault()
        assertThrows(IllegalStateException::class.java) { vault.install(archive(entries)) { error("Native initialization failed") } }
        assertNull(vault.installed())
        assertFalse(File(folder.root, ".incoming").exists())
        File(folder.root, ".incoming").mkdir()
        vault.install(archive(entries)) {}
        assertNotNull(vault.installed())
    }
}
