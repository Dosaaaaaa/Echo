package com.veil.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.veil.messages.data.Channel
import com.veil.messages.data.MessageStore
import com.veil.messages.data.SecureStore
import com.veil.messages.util.Contacts
import com.veil.messages.util.Notifications

/** Captures inbound text messages and files them into the unified inbox. */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION &&
            action != Telephony.Sms.Intents.SMS_DELIVER_ACTION
        ) return
        SecureStore.init(context)
        MessageStore.load()

        // Multipart messages arrive as several PDUs from the same sender — stitch them.
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = parts.firstOrNull()?.displayOriginatingAddress ?: return
        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val ts = parts.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        if (body.isEmpty()) return

        MessageStore.addIncoming(Channel.SMS, sender, body, ts)

        // When Veil is the default app, both SMS_DELIVER and SMS_RECEIVED fire — only
        // notify once. Otherwise SMS_RECEIVED is the only broadcast we get.
        val isDefault = context.packageName == Telephony.Sms.getDefaultSmsPackage(context)
        val shouldNotify = if (isDefault)
            action == Telephony.Sms.Intents.SMS_DELIVER_ACTION
        else
            action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION
        if (shouldNotify) {
            Notifications.notifyMessage(context, sender, Contacts.nameFor(context, sender), body)
        }
    }
}
