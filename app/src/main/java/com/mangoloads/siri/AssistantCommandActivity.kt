package com.mangoloads.siri

import android.os.Bundle
import android.os.SystemClock

/** Non-exported assistant task. Normal launcher intents cannot request automatic capture. */
class AssistantCommandActivity : MainActivity() {
    override val compactAssistantSurface = true
    private var pendingActivation = false
    private var issuedAt = -1L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Never auto-listen on task restoration, configuration change or an old intent.
        pendingActivation = state == null
        issuedAt = intent.getLongExtra(EXTRA_ISSUED, -1L)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !pendingActivation) return
        pendingActivation = false
        val current = fresh(issuedAt, SystemClock.elapsedRealtime())
        FridayTrace.event(this, TraceSource.NATIVE, TraceEvent.ASSISTANT_FOCUS, current.bit())
        if (current) activateFromSystemAssistant()
        else showAssistantNotice("That request expired. Start a fresh assistant gesture or open Friday from the app.")
    }

    companion object {
        internal const val EXTRA_ISSUED = "com.mangoloads.siri.ASSISTANT_ISSUED"
        internal fun fresh(issued: Long, now: Long) = issued >= 0 && now >= issued && now - issued <= 5_000L
    }
}
