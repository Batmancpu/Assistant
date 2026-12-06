package com.mangoloads.siri

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

private const val MAX_PACK_BYTES = 96L * 1024 * 1024
private const val MIN_IMPORT_SPACE = 2 * MAX_PACK_BYTES

/** Files are installed as an immutable, versioned set under app-private storage. */
internal class ModelVault(
    private val root: File,
    private val revision: String,
    private val manifest: ByteArray,
    private val hashes: Map<String, String>
) {
    fun installed(): File? = File(root, revision).takeIf { directory ->
        directory.isDirectory && hashes.keys.all { File(directory, it).isFile }
    }

    private data class Stamp(val name: String, val length: Long, val modified: Long)
    private var lastVerified: List<Stamp>? = null
    private companion object { val importLock = Any() }

    /** Called on the model executor before constructing JNI objects. */
    fun verify(directory: File): Boolean = verifyWhile(directory) { true }

    fun verifyWhile(directory: File, keepGoing: () -> Boolean): Boolean = synchronized(importLock) {
        if (!keepGoing()) return false
        if (directory != installed()) return false
        val stamps = hashes.keys.map { name ->
            val file = File(directory, name)
            Stamp(name, file.length(), file.lastModified())
        }
        if (stamps == lastVerified) return true
        val buffer = ByteArray(64 * 1024)
        for ((name, expected) in hashes) {
            val file = File(directory, name)
            if (file.length() !in 1..MAX_PACK_BYTES) return false
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                while (true) {
                    if (!keepGoing()) return false
                    val size = input.read(buffer)
                    if (size < 0) break
                    digest.update(buffer, 0, size)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != expected) return false
        }
        if (!keepGoing()) return false
        lastVerified = stamps
        true
    }

    fun reset(): Boolean = synchronized(importLock) {
        lastVerified = null
        File(root, revision).deleteRecursively() && File(root, ".incoming").deleteRecursively() &&
            File(root, ".previous-$revision").deleteRecursively()
    }

    fun install(input: InputStream, smokeTest: (File) -> Unit): File = installWhile(input, { true }, smokeTest)

    fun installWhile(input: InputStream, keepGoing: () -> Boolean, smokeTest: (File) -> Unit): File = synchronized(importLock) {
        check(keepGoing())
        val destination = File(root, revision)
        val previous = File(root, ".previous-$revision")
        // Recover the pre-commit destination after process death between the two renames.
        if (!destination.exists() && previous.exists()) check(previous.renameTo(destination))
        installed()?.let { if (verifyWhile(it, keepGoing)) { previous.deleteRecursively(); return it } }
        check(keepGoing())
        check(root.isDirectory || root.mkdirs())
        val requiredSpace = if (revision.startsWith("gigaspeech-kws")) 24L * 1024 * 1024 else MIN_IMPORT_SPACE
        check(root.usableSpace >= requiredSpace) { "Insufficient model storage" }
        // One app process owns imports. Clean leftovers from interrupted installations.
        File(root, ".incoming").deleteRecursively()
        val staging = File(root, ".incoming")
        check(staging.mkdir())
        val zip = File(staging, "pack.zip")
        val payload = File(staging, "payload")
        try {
            check(payload.mkdir())
            copyBounded(input, zip, MAX_PACK_BYTES, keepGoing = keepGoing)
            ZipFile(zip).use { archive ->
                val required = hashes.keys + "model.properties"
                val entries = archive.entries().toList()
                require(entries.size == required.size && entries.map { it.name }.toSet() == required)
                require(entries.all { !it.isDirectory && it.method == ZipEntry.STORED && it.size in 1..MAX_PACK_BYTES })
                val metadata = archive.getEntry("model.properties")
                require(metadata.size == manifest.size.toLong())
                archive.getInputStream(metadata).use { require(it.readNBytes(manifest.size + 1).contentEquals(manifest)) }
                for ((name, expected) in hashes) {
                    val entry = archive.getEntry(name)
                    archive.getInputStream(entry).use { source ->
                        require(copyBounded(source, File(payload, name), entry.size, exact = true, keepGoing = keepGoing) == expected) { "Invalid model hash" }
                    }
                }
            }
            check(keepGoing())
            smokeTest(payload)
            check(keepGoing())
            if (previous.exists()) check(previous.deleteRecursively())
            if (destination.exists()) check(destination.renameTo(previous)) { "Could not stage existing model" }
            if (!payload.renameTo(destination)) {
                if (previous.exists()) check(previous.renameTo(destination)) { "Could not restore previous model" }
                error("Could not commit model files")
            }
            previous.deleteRecursively()
            lastVerified = null
            return destination
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun copyBounded(source: InputStream, destination: File, limit: Long, exact: Boolean = false, keepGoing: () -> Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileOutputStream(destination).use { output ->
            val buffer = ByteArray(64 * 1024)
            var count = 0L
            while (true) {
                check(keepGoing()) { "Model work cancelled" }
                val read = source.read(buffer)
                if (read < 0) break
                count += read
                require(count <= limit) { "Model archive exceeds size limit" }
                output.write(buffer, 0, read)
                digest.update(buffer, 0, read)
            }
            require(!exact || count == limit) { "Unexpected model entry size" }
            output.fd.sync()
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
