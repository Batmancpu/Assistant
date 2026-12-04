package com.mangoloads.siri
import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.Properties

internal class WakeModelFiles(private val context: Context) {
    val asr by lazy {
        val manifest = context.assets.open("model.properties").use { it.readBytes() }
        val descriptor = Properties().apply { manifest.inputStream().use { load(it) } }
        val files = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")
        val hashes = files.associateWith { descriptor.getProperty(it) }.toMutableMap()
        for (name in listOf("NOTICE.md", "sherpa-onnx-LICENSE")) {
            val bytes = context.assets.open("licenses/$name").use { it.readBytes() }
            hashes[name] = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
        ModelVault(File(context.noBackupFilesDir, "models"), descriptor.getProperty("revision"), manifest, hashes)
    }
    val wake by lazy {
        val manifest = context.assets.open("kws.properties").use { it.readBytes() }
        val descriptor = Properties().apply { manifest.inputStream().use { load(it) } }
        val files = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt", "UPSTREAM-README.md")
        val hashes = files.associateWith { descriptor.getProperty(it) }.toMutableMap()
        val pinnedAssets = mapOf("keywords.txt" to "kws-keywords.txt", "LICENSE" to "licenses/sherpa-onnx-LICENSE")
        for ((name, source) in pinnedAssets) {
            val bytes = context.assets.open(source).use { it.readBytes() }
            hashes[name] = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
        ModelVault(File(context.noBackupFilesDir, "wake-models"), descriptor.getProperty("revision"), manifest, hashes)
    }
}
