package com.mangoloads.siri

import android.app.Activity
import android.app.AlertDialog
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

internal class ReminderPanel(private val activity: Activity, private val allowed: () -> Boolean,
    private val report: (String) -> Unit) {
    private val store = ReminderStore(activity)
    private var open: AlertDialog? = null

    fun resume() {
        if (!allowed()) return
        Thread({ try { store.reconcile() } catch (e: Exception) { FridayTrace.exception(activity, TraceSource.ACTION, e, 4L) } }, "friday-reminder-resume").start()
    }

    fun show() {
        if (!allowed()) return
        try {
            val reminders = store.read().sortedBy { it.at }
            val labels = listOf("New reminder") + reminders.map {
                "${ReminderInput.formatter.format(it.at)} · ${it.label}" + if (it.notified) " · Due" else ""
            }
            display(AlertDialog.Builder(activity).setTitle("Friday reminders")
                .setItems(labels.toTypedArray()) { _, index ->
                    if (allowed()) if (index == 0) edit(null) else edit(reminders[index - 1])
                }.setNegativeButton("Close", null).create())
        } catch (_: Exception) {
            report("Reminder history unavailable")
        }
    }

    fun review(spoken: NativeCommand.ReminderDraft) {
        if (!allowed()) return
        val date = java.time.LocalDate.now().plusDays(if (spoken.tomorrow) 1 else 0)
        val draft = FridayReminder(UUID.randomUUID().toString(), date.atTime(spoken.hour, spoken.minute), spoken.text)
        edit(draft, isNew = true)
    }

    private fun edit(item: FridayReminder?, isNew: Boolean = item == null) {
        val fields = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val label = EditText(activity).apply {
            hint = "Reminder"
            filters = arrayOf(android.text.InputFilter.LengthFilter(240))
            isSaveEnabled = false
            setText(item?.label.orEmpty())
        }
        val date = EditText(activity).apply {
            hint = "YYYY-MM-DD HH:MM"
            isSaveEnabled = false
            setText(ReminderInput.formatter.format(item?.at ?: LocalDateTime.now().plusHours(1)))
        }
        fields.addView(label)
        fields.addView(date)
        val dialog = AlertDialog.Builder(activity).setTitle(if (isNew) "Review new reminder" else "Edit reminder")
            .setView(fields).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                if (allowed()) {
                    val value = ReminderInput.parse(item?.id ?: UUID.randomUUID().toString(), date.text.toString(),
                        label.text.toString(), ZoneId.systemDefault())
                    report(safely {
                        if (value != null && store.save(value)) "Reminder saved" else "Choose a valid future date, time and reminder"
                    })
                }
            }
        if (item != null && !isNew) dialog.setNeutralButton("Remove") { _, _ ->
            if (allowed()) removeWithUndo(item.id)
        }
        display(dialog.create())
    }

    private fun removeWithUndo(id: String) {
        val removed = try { store.remove(id) } catch (_: Exception) { null }
        if (removed == null) {
            report("Reminder unavailable")
            return
        }
        val expires = android.os.SystemClock.elapsedRealtime() + 20_000L
        display(AlertDialog.Builder(activity).setTitle("Reminder removed")
            .setNegativeButton("Close", null)
            .setPositiveButton("Undo") { _, _ ->
                if (allowed() && android.os.SystemClock.elapsedRealtime() < expires) {
                    report(safely { if (store.save(removed)) "Reminder restored" else "Reminder can no longer be restored" })
                }
            }.create())
    }

    private fun display(dialog: AlertDialog) {
        open?.dismiss()
        open = dialog
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    fun pause() {
        open?.dismiss()
        open = null
    }

    private fun safely(block: () -> String): String = try { block() } catch (_: Exception) { "Reminder storage or scheduling unavailable" }
}
