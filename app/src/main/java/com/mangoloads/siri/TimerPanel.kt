package com.mangoloads.siri

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import java.util.Locale
import java.util.UUID

internal class TimerPanel(private val activity: Activity, private val allowed: () -> Boolean,
    private val report: (String) -> Unit) {
    private val store = TimerStore(activity)
    private val selection = TimerContext()
    private val handler = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private var actionDialog: AlertDialog? = null
    private var snapshot = emptyList<FridayTimer>()
    private var rows: LinearLayout? = null
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (rows != null) handler.postDelayed(this, 1000)
        }
    }

    fun create(seconds: Int): String = safely {
        if (!allowed()) return@safely "Unlock Friday to create a timer"
        val id = UUID.randomUUID().toString()
        if (!store.create(id, seconds * 1000L)) return@safely "Timer limit reached"
        selection.select(id, store.clock().elapsed)
        "Timer started"
    }

    fun apply(change: NativeCommand.TimerEdit): String = safely {
        if (!allowed()) return@safely "Unlock Friday to change a timer"
        val now = store.clock().elapsed
        val id = selection.resolve(now) ?: return@safely "Select a timer first"
        if (!store.change(id, change.action, change.seconds * 1000L)) return@safely "Timer change unavailable"
        if (change.action == TimerChange.CANCEL) selection.clear() else selection.select(id, now)
        "Timer updated"
    }

    /** Select the timer created by the shared direct executor for contextual edits. */
    fun selectCreated(id: String) {
        if (!allowed()) return
        try { if (store.read().any { it.id == id }) selection.select(id, store.clock().elapsed) }
        catch (_: Exception) { /* Timer exists independently; selection is optional. */ }
    }

    fun resume() { try { store.reconcile() } catch (_: Exception) { } }

    fun show() {
        if (!allowed()) return
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val controls = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(Button(activity).apply {
            text = "New timer"
            setOnClickListener { durationEditor() }
        })
        panel.addView(controls)
        rows = controls
        val next = AlertDialog.Builder(activity).setTitle("Friday timers")
            .setView(android.widget.ScrollView(activity).apply { addView(panel) })
            .setNegativeButton("Close", null).create()
        dialog = next
        next.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        next.setOnDismissListener {
            handler.removeCallbacks(tick)
            rows = null
            dialog = null
        }
        next.show()
        try { updateSnapshot(); tick.run() } catch (_: Exception) { report("Stored timers unavailable"); pause() }
    }

    fun pause() {
        selection.clear()
        actionDialog?.dismiss()
        actionDialog = null
        dialog?.dismiss()
    }

    private fun updateSnapshot() {
        store.reconcile()
        snapshot = store.read()
    }

    private fun refresh() {
        val list = rows ?: return
        if (!allowed()) { pause(); return }
        try {
            val now = store.clock()
            if (snapshot.any { !it.paused && it.remaining(now) == 0L }) updateSnapshot()
            val timers = snapshot
            if (list.childCount != timers.size) {
                list.removeAllViews()
                timers.forEach { _ -> list.addView(Button(activity)) }
            }
            timers.forEachIndexed { index, timer ->
                val button = list.getChildAt(index) as Button
                val seconds = (timer.remaining(now) + 999) / 1000
                val clock = String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                button.text = if (timer.paused) "$clock · paused" else clock
                button.setOnClickListener { actions(timer.id, timer.paused) }
            }
        } catch (_: Exception) {
            report("Stored timers unavailable")
            pause()
        }
    }

    private fun durationEditor(id: String? = null) {
        if (!allowed()) return
        val input = android.widget.EditText(activity).apply {
            hint = "Minutes (1–1440)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
        }
        actionDialog?.dismiss()
        actionDialog = AlertDialog.Builder(activity).setTitle(if (id == null) "New timer" else "Replace remaining time")
            .setView(input).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                if (allowed()) {
                    val minutes = input.text.toString().toIntOrNull()
                    if (minutes == null || minutes !in 1..1440) report("Enter between 1 and 1440 minutes")
                    else {
                        report(if (id == null) create(minutes * 60) else safely {
                            if (store.change(id, TimerChange.REPLACE, minutes * 60_000L)) "Timer updated" else "Timer unavailable"
                        })
                        try { updateSnapshot(); refresh() } catch (_: Exception) { report("Stored timers unavailable") }
                    }
                }
            }.create().also { it.show() }
    }

    private fun actions(id: String, paused: Boolean) {
        if (!allowed()) return
        selection.select(id, store.clock().elapsed)
        val modes = listOf(
            (if (paused) "Resume" else "Pause") to (if (paused) TimerChange.RESUME else TimerChange.PAUSE),
            "Add one minute" to TimerChange.ADD, "Subtract one minute" to TimerChange.SUBTRACT
        )
        actionDialog = AlertDialog.Builder(activity)
            .setTitle("Change selected timer")
            .setItems((modes.map { it.first } + listOf("Replace remaining time", "Cancel timer")).toTypedArray()) { _, index ->
                if (allowed() && index == modes.size) durationEditor(id)
                else if (allowed()) {
                    val mode = modes.getOrNull(index)?.second ?: TimerChange.CANCEL
                    val amount = if (mode == TimerChange.ADD || mode == TimerChange.SUBTRACT) 60_000L else 0L
                    report(safely { if (store.change(id, mode, amount)) "Timer updated" else "Timer no longer available" })
                    try { updateSnapshot(); refresh() } catch (_: Exception) { report("Stored timers unavailable") }
                }
            }.setNegativeButton("Back", null).create().also {
                it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
            }
    }

    private fun safely(action: () -> String): String = try { action() } catch (_: Exception) { "Timer storage or scheduling unavailable" }
}
