package com.mangoloads.siri

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.view.View
import android.widget.Button

/** The system-bound process contains no model or recording engine. */
class FridayAssistantService : VoiceInteractionService() {
    private var registered = false
    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> WakeLifecycleReceiver.LOCK
                Intent.ACTION_USER_PRESENT -> WakeLifecycleReceiver.UNLOCK
                else -> return
            }
            sendBroadcast(Intent(this@FridayAssistantService, WakeLifecycleReceiver::class.java).setAction(action))
        }
    }
    override fun onReady() {
        super.onReady()
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
        if (!registered) {
            registerReceiver(screenEvents, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
            }, Context.RECEIVER_NOT_EXPORTED)
            registered = true
        }
        if (WakeLifecycle.awake(this)) sendBroadcast(Intent(this, WakeLifecycleReceiver::class.java).setAction(WakeLifecycleReceiver.UNLOCK))
    }
    override fun onShutdown() {
        if (registered) { unregisterReceiver(screenEvents); registered = false }
        super.onShutdown()
    }
    override fun onDestroy() {
        if (registered) { unregisterReceiver(screenEvents); registered = false }
        super.onDestroy()
    }
}

class FridayAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = FridayAssistantSession(this)
}

private class FridayAssistantSession(context: Context) : VoiceInteractionSession(context) {
    private var card: FridayCard? = null
    private var launchPending = false

    override fun onCreate() {
        super.onCreate()
        setDisabledShowContext(SHOW_WITH_ASSIST or SHOW_WITH_SCREENSHOT)
    }

    override fun onCreateContentView(): View = FridayCard(context).apply {
        card = this
        render(CardPhase.RESULT, "Speak a command using Friday", title = "Friday")
        addControl(Button(context).apply {
            text = "Start listening"
            setOnClickListener { openCommandTask() }
        })
        addControl(Button(context).apply {
            text = "Cancel"
            setOnClickListener { hide() }
        })
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        FridayTrace.event(context, TraceSource.NATIVE, TraceEvent.ASSISTANT_SHOW, ((showFlags and (SHOW_SOURCE_ASSIST_GESTURE or SHOW_SOURCE_PUSH_TO_TALK)) != 0).bit())
        // Only the system's gesture/button sources auto-start. Application and
        // unknown sources require an explicit tap. Ignore caller-supplied args.
        if ((showFlags and (SHOW_SOURCE_ASSIST_GESTURE or SHOW_SOURCE_PUSH_TO_TALK)) != 0) {
            openCommandTask()
        }
    }

    private fun openCommandTask() {
        if (launchPending) return
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !WakeLifecycle.awake(context)) {
            FridayTrace.event(context, TraceSource.NATIVE, TraceEvent.ASSISTANT_LAUNCH, 0L)
            card?.render(CardPhase.ERROR, "Unlock the phone before using Friday")
            return
        }
        launchPending = true
        try {
            val intent = Intent(context, AssistantCommandActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(AssistantCommandActivity.EXTRA_ISSUED, android.os.SystemClock.elapsedRealtime())
            startAssistantActivity(intent)
            FridayTrace.event(context, TraceSource.NATIVE, TraceEvent.ASSISTANT_LAUNCH, 1L)
            // The assistant task owns the interaction now; never run a second
            // recognizer in the system-bound service.
            hide()
        } catch (e: RuntimeException) {
            FridayTrace.exception(context, TraceSource.NATIVE, e, 1L)
            FridayTrace.event(context, TraceSource.NATIVE, TraceEvent.ASSISTANT_LAUNCH, 0L)
            launchPending = false
            card?.render(CardPhase.ERROR, "Assistant launch unavailable. Open Friday from the launcher.")
        }
    }

    override fun onHide() {
        launchPending = false
        super.onHide()
    }

    override fun onDestroy() {
        card = null
        super.onDestroy()
    }
}

/** Android 15 requires a recognition service entry. Friday does not offer system dictation. */
class FridaySystemRecognitionService : android.speech.RecognitionService() {
    override fun onStartListening(intent: Intent?, listener: Callback) {
        listener.error(android.speech.SpeechRecognizer.ERROR_CLIENT)
    }
    override fun onStopListening(listener: Callback) = Unit
    override fun onCancel(listener: Callback) = Unit
}
