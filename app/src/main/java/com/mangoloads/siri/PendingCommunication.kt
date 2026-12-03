package com.mangoloads.siri

enum class CommunicationChannel(val label: String, val draftRequired: Boolean) {
    DIAL("Phone call", false), SMS("Text message", true),
    WHATSAPP("WhatsApp message", true), WHATSAPP_VIDEO("WhatsApp video call", false)
}

internal data class SelectedRecipient(val name: String, val number: String) {
    companion object {
        fun fromContact(name: String, rawNumber: String): SelectedRecipient? {
            val display = name.trim()
            if (display.isEmpty() || display.length > 150 || display.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) return null
            if (!rawNumber.matches(Regex("[+0-9 .()-]{7,40}"))) return null
            val number = rawNumber.filter { it == '+' || it in '0'..'9' }
            if (!number.matches(Regex("\\+?[0-9]{7,15}"))) return null
            return SelectedRecipient(display, number)
        }
    }
}

internal class PendingCommunication(
    val recipient: SelectedRecipient,
    val channel: CommunicationChannel,
    val draft: String,
    val expiresAt: Long
)

internal class CommunicationConfirmation {
    private var pending: PendingCommunication? = null

    fun prepare(recipient: SelectedRecipient, channel: CommunicationChannel, draft: String, now: Long): PendingCommunication? {
        cancel()
        if (channel.draftRequired && (draft.isBlank() || draft.length > 500)) return null
        if (!channel.draftRequired && draft.isNotEmpty()) return null
        if (channel in listOf(CommunicationChannel.WHATSAPP, CommunicationChannel.WHATSAPP_VIDEO)
            && !recipient.number.startsWith("+")) return null
        return PendingCommunication(recipient, channel, draft, now + 45_000).also { pending = it }
    }

    fun consume(candidate: PendingCommunication, now: Long, unlocked: Boolean): PendingCommunication? {
        if (candidate !== pending) return null
        cancel()
        return candidate.takeIf { unlocked && now < it.expiresAt }
    }

    fun cancel() { pending = null }
}
