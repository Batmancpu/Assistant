package com.mangoloads.siri

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Telephony
import android.telecom.TelecomManager
import android.text.InputFilter
import android.view.WindowManager
import android.view.Gravity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.ScrollView
import android.widget.EditText

internal class CommunicationFlow(
    private val activity: Activity,
    private val allowed: () -> Boolean,
    private val cancelModel: () -> java.io.File?,
    private val report: (String) -> Unit
) {
    private val confirmation = CommunicationConfirmation()
    private var pickerChannel: CommunicationChannel? = null
    private var selected: Pair<CommunicationChannel, Uri>? = null
    private var dialog: AlertDialog? = null
    private var voiceMonitor: VoiceCancelMonitor? = null
    @Volatile private var activeVoiceReview: PendingCommunication? = null

    fun pick(channel: CommunicationChannel) {
        if (!allowed()) return
        clear()
        pickerChannel = channel
        val picker = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
        try {
            activity.startActivityForResult(picker, REQUEST_CONTACT)
        } catch (_: ActivityNotFoundException) {
            clear()
            report("Android contact picker unavailable")
        } catch (_: SecurityException) {
            clear()
            report("Android denied contact selection")
        }
    }

    fun receive(result: Int, data: Intent?) {
        val channel = pickerChannel
        pickerChannel = null
        val uri = data?.data
        if (result != Activity.RESULT_OK || channel == null || uri?.scheme != "content"
            || uri.authority != ContactsContract.AUTHORITY) return
        selected = channel to uri
        resumePendingSelection()
    }

    fun resumePendingSelection() {
        if (!allowed()) return
        val (channel, uri) = selected ?: return
        selected = null
        val recipient = try {
            val fields = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
            activity.contentResolver.query(uri, fields, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) null else {
                    val name = cursor.getString(0).orEmpty()
                    val number = cursor.getString(1).orEmpty()
                    if (cursor.moveToNext()) null else SelectedRecipient.fromContact(name, number)
                }
            }
        } catch (_: RuntimeException) {
            null
        }
        if (recipient == null) {
            report("Choose a contact's single phone number")
            return
        }
        if (channel.draftRequired) editDraft(channel, recipient) else review(channel, recipient, "")
    }

    private fun editDraft(channel: CommunicationChannel, recipient: SelectedRecipient) {
        val editor = EditText(activity).apply {
            hint = "Message"
            filters = arrayOf(InputFilter.LengthFilter(500))
            minLines = 3
            isSaveEnabled = false
        }
        val next = AlertDialog.Builder(activity)
            .setTitle(channel.label)
            .setMessage("${recipient.name}\n${recipient.number}")
            .setView(editor)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Review draft") { _, _ -> review(channel, recipient, editor.text.toString()) }
            .create()
        show(next)
    }

    private fun review(channel: CommunicationChannel, recipient: SelectedRecipient, draft: String) {
        if (!allowed()) return
        val pending = confirmation.prepare(recipient, channel, draft, SystemClock.elapsedRealtime())
        if (pending == null) {
            report("A non-empty draft or an international number is required for this handoff")
            return
        }
        val destination = when (channel) {
            CommunicationChannel.DIAL -> "Open dialer"
            CommunicationChannel.SMS, CommunicationChannel.WHATSAPP -> "Open draft"
            CommunicationChannel.WHATSAPP_VIDEO -> "Open WhatsApp contact"
        }
        val detail = if (draft.isNotEmpty()) "\n\n$draft" else ""
        val instruction = when (channel) {
            CommunicationChannel.DIAL -> "Tap Call in the dialer to place the call."
            CommunicationChannel.SMS, CommunicationChannel.WHATSAPP -> "Review and tap Send in the destination app."
            CommunicationChannel.WHATSAPP_VIDEO -> "Use WhatsApp's video button to place the call."
        }
        val card = FridayCard(activity).apply {
            render(CardPhase.CONFIRMATION, "${recipient.name}\n${recipient.number}$detail\n\n$instruction", channel.label)
        }
        val review = AlertDialog.Builder(activity)
            .setView(ScrollView(activity).apply { addView(card) })
            .setNegativeButton("Cancel") { _, _ -> confirmation.cancel() }
            .setPositiveButton(destination) { _, _ ->
                val confirmed = confirmation.consume(pending, SystemClock.elapsedRealtime(),
                    allowed() && voiceMonitor?.cancelledBySpeech != true)
                if (confirmed == null) report("Communication review expired") else handoff(confirmed)
            }.create()
        review.setOnCancelListener { confirmation.cancel() }
        review.setOnDismissListener {
            if (activeVoiceReview === pending) activeVoiceReview = null
            stopVoiceMonitor()
        }
        activeVoiceReview = pending
        show(review)
        review.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(
            if ((activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES) 0xFFFFA99D.toInt() else 0xFF9E2C29.toInt())
        review.window?.apply {
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            val offset = (16 * activity.resources.displayMetrics.density).toInt()
            attributes = attributes.apply { y = offset }
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val voiceEnabled = activity.getSharedPreferences("friday-feedback", android.content.Context.MODE_PRIVATE)
            .getBoolean("voice-cancel", false)
        if (voiceEnabled && activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val monitor = VoiceCancelMonitor(activity, cancelModel) {
                activeVoiceReview === pending && allowed() &&
                    confirmation.isCurrent(pending, SystemClock.elapsedRealtime())
            }
            voiceMonitor = monitor
            monitor.start({ active ->
                if (dialog === review && review.isShowing) {
                    card.render(CardPhase.CONFIRMATION,
                        "${recipient.name}\n${recipient.number}$detail\n\n$instruction" +
                            if (active) "\n\nListening for Cancel" else "", channel.label)
                }
            }, {
                if (dialog === review && review.isShowing && allowed()) {
                    confirmation.cancel()
                    review.dismiss()
                    report("Communication cancelled")
                }
            })
        }
        review.window?.decorView?.postDelayed({
            if (dialog === review && review.isShowing) {
                confirmation.cancel()
                review.dismiss()
                report("Communication review expired")
            }
        }, 45_000)
    }

    private fun handoff(pending: PendingCommunication) {
        val number = pending.recipient.number
        val intent = when (pending.channel) {
            CommunicationChannel.DIAL -> {
                val dialer = activity.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
                if (dialer.isNullOrBlank()) {
                    report("No default dialer configured")
                    return
                }
                Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).setPackage(dialer)
            }
            CommunicationChannel.SMS -> {
                val sms = Telephony.Sms.getDefaultSmsPackage(activity)
                if (sms.isNullOrBlank()) {
                    report("No default text messaging app configured")
                    return
                }
                Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
                    .setPackage(sms)
                    .putExtra("sms_body", pending.draft)
            }
            CommunicationChannel.WHATSAPP, CommunicationChannel.WHATSAPP_VIDEO -> {
                val link = Uri.Builder().scheme("https").authority("wa.me").appendPath(number.drop(1))
                if (pending.channel.draftRequired) link.appendQueryParameter("text", pending.draft)
                Intent(Intent.ACTION_VIEW, link.build()).setPackage("com.whatsapp")
            }
        }
        try {
            activity.startActivity(intent)
            report("Communication handoff requested")
        } catch (_: ActivityNotFoundException) {
            report("Destination app unavailable")
        } catch (_: SecurityException) {
            report("Android denied this communication handoff")
        }
    }

    private fun show(next: AlertDialog) {
        dialog?.dismiss()
        dialog = next
        next.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        next.show()
    }

    private fun stopVoiceMonitor() {
        voiceMonitor?.stop()
        voiceMonitor = null
    }

    fun pause() {
        stopVoiceMonitor()
        activeVoiceReview = null
        confirmation.cancel()
        dialog?.dismiss()
        dialog = null
        selected = null
    }

    fun clear() {
        pause()
        pickerChannel = null
    }

    companion object { const val REQUEST_CONTACT = 402 }
}
