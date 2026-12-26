package com.veil.messages.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsMessage
import com.veil.messages.data.MessageStore
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.SecureStore
import com.veil.messages.util.Notifications

/**
 * Where the radio reports back on a message Echo sent: once per part when it leaves the phone,
 * and again per part if the network returns a status report saying it arrived.
 *
 * **Declared in the manifest rather than registered at runtime.** The send report lands in
 * seconds and would have been fine either way, but a delivery report can take minutes — and
 * arrives long after the user has closed Echo and Android has reclaimed the process. A
 * runtime-registered receiver dies with that process and the report is simply lost, leaving a
 * message stuck on "Sent" forever. A manifest receiver is started for the broadcast, so the
 * one part of this that is genuinely slow is the part that now survives.
 *
 * Nothing here can be triggered from outside: the PendingIntents name this class explicitly and
 * the receiver is not exported.
 */
class SmsStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val messageId = intent.getStringExtra(EXTRA_MESSAGE_ID) ?: return
        // Which part of a multipart message this is, and how many there are in total.
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        val isLastPart = part >= partCount - 1

        val reported = when (intent.action) {
            ACTION_SENT -> when {
                resultCode != Activity.RESULT_OK -> MsgStatus.FAILED
                // Only the final part promotes the message: the earlier ones being on their way
                // says nothing about whether the whole text left. A failure, by contrast, counts
                // from any part, and MessageStore.nextStatus makes it stick.
                isLastPart -> MsgStatus.SENT
                else -> null
            }
            ACTION_DELIVERED -> deliveryOutcome(intent)?.takeIf {
                it == MsgStatus.FAILED || isLastPart
            }
            else -> return
        } ?: return

        // A cold process is the normal case for a delivery report, so the store has to be
        // opened here rather than assumed.
        SecureStore.init(context)
        MessageStore.load()
        MessageStore.advanceStatus(messageId, reported)
        if (reported == MsgStatus.FAILED) {
            intent.getStringExtra(EXTRA_TELL_IF_FAILED)
                ?.let { Notifications.notifyNotSent(context, it, messageId) }
        }
    }

    /**
     * What the status report in [intent] says, or null to leave the message alone.
     *
     * The platform fills the report's raw PDU into the delivery intent, which is the only
     * place the outcome actually lives — the broadcast fires the same way whether the message
     * arrived or was permanently rejected, so trusting its result code alone would mark a
     * failed message "Delivered".
     *
     * The fallback below is the one guess in this file, and it is deliberate: if the PDU is
     * missing or unparseable there is nothing left to read, and a device that broadcasts a
     * delivery intent at all is telling us *something* came back. Treating that as delivered
     * on RESULT_OK is better than a message that can never leave "Sent" on such a device.
     */
    private fun deliveryOutcome(intent: Intent): MsgStatus? {
        val pdu = intent.getByteArrayExtra("pdu")
        val format = intent.getStringExtra("format")
        val status = pdu?.let {
            runCatching { SmsMessage.createFromPdu(it, format)?.status }.getOrNull()
        }
        return if (status != null) DeliveryReport.classify(status)
        else if (resultCode == Activity.RESULT_OK) MsgStatus.DELIVERED
        else null
    }

    companion object {
        const val ACTION_SENT = "com.veil.messages.action.SMS_SENT"
        const val ACTION_DELIVERED = "com.veil.messages.action.SMS_DELIVERED"

        const val EXTRA_MESSAGE_ID = "com.veil.messages.extra.MESSAGE_ID"
        const val EXTRA_PART = "com.veil.messages.extra.PART"
        const val EXTRA_PART_COUNT = "com.veil.messages.extra.PART_COUNT"
        /** The address to name in a notification if this fails. Absent when someone is watching. */
        const val EXTRA_TELL_IF_FAILED = "com.veil.messages.extra.TELL_IF_FAILED"
    }
}
