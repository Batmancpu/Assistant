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

    fun create(seconds: Int): TimerMutationReceipt = safely {
        if (!allowed()) return@safely TimerMutationReceipt(TimerMutationState.REJECTED, "Unlock Friday to create a timer")
        val id = UUID.randomUUID().toString()
        val receipt = store.create(id, seconds * 1000L)
        if (receipt.state == TimerMutationState.UPDATED) selection.select(id, store.clock().elapsed)
        receipt
    }

    fun apply(change: NativeCommand.TimerEdit): TimerMutationReceipt = safely {
        if (!allowed()) return@safely TimerMutationReceipt(TimerMutationState.REJECTED, "Unlock Friday to change a timer")
        val now = store.clock().elapsed
        val active = store.read().filter { it.paused || it.remaining(store.clock()) > 0 }
        val id = selection.resolve(now)?.takeIf { candidate -> active.any { it.id == candidate } }
            ?: active.singleOrNull()?.id
            ?: return@safely TimerMutationReceipt(TimerMutationState.REJECTED, "Select a timer first")
        val receipt = store.change(id, change.action, change.seconds * 1000L)
        if (receipt.state == TimerMutationState.UPDATED) {
            if (change.action == TimerChange.CANCEL) selection.clear() else selection.select(id, now)
        }
        receipt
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
                        val result = if (id == null) create(minutes * 60) else safely {
                            store.change(id, TimerChange.REPLACE, minutes * 60_000L)
                        }
                        report(result.detail)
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
                    report(safely { store.change(id, mode, amount) }.detail)
                    try { updateSnapshot(); refresh() } catch (_: Exception) { report("Stored timers unavailable") }
                }
            }.setNegativeButton("Back", null).create().also {
                it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
            }
    }

    private fun safely(action: () -> TimerMutationReceipt): TimerMutationReceipt = try { action() } catch (_: Exception) {
        TimerMutationReceipt(TimerMutationState.UNCERTAIN, "Timer storage or scheduling failed; check timers before retrying")
    }
}
