package com.mangoloads.siri

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.InputFilter
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText

internal class PracticeTransfer(
    private val activity: Activity,
    private val vault: PracticeVault,
    private val allowed: () -> Boolean,
    private val report: (String) -> Unit
) {
    private var selected: Pair<Uri, Boolean>? = null
    private var dialog: AlertDialog? = null
    private var generation = 0

    fun choose(export: Boolean) {
        if (!allowed()) return
        val request = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
        if (export) request.putExtra(Intent.EXTRA_TITLE, "Friday-practice.frp")
        try {
            activity.startActivityForResult(request, if (export) EXPORT else IMPORT)
        } catch (_: ActivityNotFoundException) {
            report("Android file picker unavailable")
        }
    }

    fun selected(request: Int, result: Int, uri: Uri?) {
        if (result != Activity.RESULT_OK || uri == null) return
        if (uri.scheme != "content" || uri.authority !in LOCAL_PROVIDERS) {
            report("Choose the device's local Downloads or internal storage")
            return
        }
        selected = uri to (request == EXPORT)
        resumePendingTransfer()
    }

    fun resumePendingTransfer() {
        if (!allowed()) return
        val (uri, export) = selected ?: return
        selected = null
        val editor = EditText(activity).apply {
            hint = "Passphrase, at least 12 characters"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(128))
            isSaveEnabled = false
        }
        val next = AlertDialog.Builder(activity).setTitle(if (export) "Export encrypted practice" else "Import encrypted practice")
            .setMessage(if (export) "Keep the passphrase for restoring this file." else "Import merges practice counts and preserves existing counts.")
            .setView(editor).setNegativeButton("Cancel", null)
            .setPositiveButton(if (export) "Export" else "Import") { _, _ ->
                if (allowed()) {
                    val password = CharArray(editor.text.length) { editor.text[it] }
                    editor.text.clear()
                    if (password.size < 12) {
                        password.fill('\u0000')
                        report("Passphrase is too short")
                    } else transfer(uri, export, password)
                }
            }.create()
        dialog = next
        next.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        next.show()
    }

    private fun transfer(uri: Uri, export: Boolean, password: CharArray) {
        val request = ++generation
        val snapshot = if (export) {
            try { vault.read() } catch (_: Exception) {
                password.fill('\u0000')
                report("Practice history unavailable")
                return
            }
        } else null
        Thread({
            val result = try {
                if (snapshot != null) {
                    val bytes = PortablePractice.encrypt(snapshot, password)
                    val output = activity.contentResolver.openOutputStream(uri, "wt") ?: error("File unavailable")
                    output.use { it.write(bytes) }
                    "Encrypted practice exported" to null
                } else {
                    val input = activity.contentResolver.openInputStream(uri) ?: error("File unavailable")
                    val bytes = input.use { it.readNBytes(257) }
                    "Practice merged" to PortablePractice.decrypt(bytes, password)
                }
            } catch (_: Exception) {
                "Practice file could not be verified" to null
            } finally { password.fill('\u0000') }
            activity.runOnUiThread {
                if (!allowed() || request != generation) return@runOnUiThread
                try {
                    result.second?.let(vault::mergePortable)
                    report(result.first)
                } catch (_: Exception) { report("Practice import could not be committed") }
            }
        }, "friday-practice-transfer").start()
    }

    fun pause() {
        generation++
        dialog?.dismiss()
        dialog = null
        selected = null
    }

    companion object {
        const val EXPORT = 410
        const val IMPORT = 411
        private val LOCAL_PROVIDERS = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")
    }
}
