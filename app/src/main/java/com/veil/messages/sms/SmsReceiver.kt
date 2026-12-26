package com.veil.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.veil.messages.data.Channel
import com.veil.messages.data.MessageStore
import com.veil.messages.data.Muted
import com.veil.messages.data.NO_SUBSCRIPTION
import com.veil.messages.data.SecureStore
import com.veil.messages.debug.DebugTools
import com.veil.messages.util.Contacts
import com.veil.messages.util.DefaultSms
import com.veil.messages.util.Notifications

/** Captures inbound text messages and files them into the unified inbox. */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION &&
            action != Telephony.Sms.Intents.SMS_DELIVER_ACTION
        ) return
        // Whether Echo is the app the platform hands this text to, or merely one of the
        // listeners the radio broadcast reaches.
        val isDefault = DefaultSms.isDefault(context)

        // The debug rig listens and files nothing. It runs beside the real install with
        // RECEIVE_SMS granted, so without this it keeps its own copy of every text the phone
        // receives — real messages in the one store that is supposed to hold only fabricated
        // ones, and a second notification for each. Never skipped when Echo does hold the
        // role: then this broadcast is the only place the message exists.
        if (!DebugTools.RECEIVES_LIVE_SMS && !isDefault) return

        SecureStore.init(context)
        MessageStore.load()

        // Multipart messages arrive as several PDUs from the same sender — stitch them.
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = parts.firstOrNull()?.displayOriginatingAddress ?: return
        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val ts = parts.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        if (body.isEmpty()) return

        val subscriptionId = subscriptionId(intent)
        MessageStore.addIncoming(Channel.SMS, sender, body, ts, subscriptionId)

        // When Veil is the default app, both SMS_DELIVER and SMS_RECEIVED fire — only
        // notify once. Otherwise SMS_RECEIVED is the only broadcast we get.
        val shouldNotify = if (isDefault)
            action == Telephony.Sms.Intents.SMS_DELIVER_ACTION
        else
            action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION
        // A blocked number's text has just been stored like any other, and waits in Spam. It
        // only goes without announcing itself, which is the whole of what a block asks for. A
        // muted one does the same from the inbox.
        // The phone's own list needs no check here: the platform never delivers those.
        if (shouldNotify && Muted.mayAnnounce(sender)) {
            // The subscription id travels on the notification so a reply from the shade goes
            // back out on the right line even with the archive locked, where there is no
            // thread to look it up in.
            Notifications.notifyMessage(
                context, sender, Contacts.nameFor(context, sender), body, subscriptionId
            )
        }
    }

    /**
     * Which SIM this text came in on, so a reply can go back out on the same line.
     *
     * This is the whole reason dual-SIM support costs nothing: asking the phone which SIMs it
     * has needs `READ_PHONE_STATE`, but the platform already puts the subscription id in the
     * broadcast it just handed us. Two keys, because the platform writes both and the older
     * one is the one that has always been there.
     */
    private fun subscriptionId(intent: Intent): Int {
        val legacy = intent.getIntExtra("subscription", NO_SUBSCRIPTION)
        if (legacy != NO_SUBSCRIPTION) return legacy
        // SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, spelled out because the constant is API 28+.
        return intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", NO_SUBSCRIPTION)
    }
}
