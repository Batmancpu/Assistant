package com.mangoloads.siri

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The system-bound process contains no model or recording engine. */
class FridayAssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
    }
}

class FridayAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = FridayAssistantSession(this)
}

private class FridayAssistantSession(context: Context) : VoiceInteractionSession(context) {
    override fun onCreate() {
        super.onCreate()
        setDisabledShowContext(SHOW_WITH_ASSIST or SHOW_WITH_SCREENSHOT)
    }

    override fun onCreateContentView(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val padding = (24 * resources.displayMetrics.density).toInt()
        setPadding(padding, padding, padding, padding)
        addView(TextView(context).apply { text = "Friday"; textSize = 22f })
        addView(Button(context).apply {
            text = "Open Friday"
            setOnClickListener {
                if (context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false) {
                    text = "Unlock the phone to open Friday"
                    return@setOnClickListener
                }
                try {
                    startAssistantActivity(Intent(context, MainActivity::class.java))
                    hide()
                } catch (_: RuntimeException) {
                    text = "Open Friday from the launcher"
                }
            }
        })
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
