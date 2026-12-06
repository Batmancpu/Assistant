package com.mangoloads.siri
import android.os.Bundle

/** Only an explicit immutable notification PendingIntent can supply a live review nonce. */
class WakeReviewActivity : MainActivity() {
    private var nonce: String? = null
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state == null) nonce = intent.getStringExtra("nonce")
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val value = nonce ?: return
        nonce = null
        reviewBackgroundCommand(value)
    }
}
