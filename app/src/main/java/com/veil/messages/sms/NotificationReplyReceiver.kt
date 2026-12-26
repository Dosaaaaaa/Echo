package com.veil.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.veil.messages.data.Channel
import com.veil.messages.data.MessageStore
import com.veil.messages.data.NO_SUBSCRIPTION
import com.veil.messages.data.QuickReplies
import com.veil.messages.data.SecureStore
import com.veil.messages.util.Contacts
import com.veil.messages.util.Notifications

/**
 * Handles replies sent straight from a message notification — either text typed into the
 * inline reply field or a tapped canned-reply button. Sends the SMS via [SmsSender] and
 * swaps the notification for a short confirmation. Never touches the network.
 */
class NotificationReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Notifications.ACTION_REPLY) return

        val address = intent.getStringExtra(Notifications.EXTRA_ADDRESS) ?: return
        val notifId = intent.getIntExtra(Notifications.EXTRA_NOTIFICATION_ID, Notifications.threadId(address))

        // Either a canned button payload, or free text from the inline reply field.
        val canned = intent.getStringExtra(Notifications.EXTRA_CANNED_TEXT)
        val typed = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(Notifications.KEY_REPLY_TEXT)?.toString()
        val text = (canned ?: typed)?.trim()
        if (text.isNullOrEmpty()) return

        SecureStore.init(context)
        MessageStore.load()
        QuickReplies.refresh()

        // Answer on the line it arrived on — on a dual-SIM phone the other one reaches the
        // recipient from a number they don't recognise, and bills the wrong plan.
        //
        // The notification carries the line the text came in on, because this button is
        // normally pressed with Echo locked and a locked archive holds no threads to ask. The
        // store is still the fallback, for a notification posted by a build before S07.
        val carried = intent.getIntExtra(Notifications.EXTRA_SUBSCRIPTION_ID, NO_SUBSCRIPTION)
        val subscriptionId = if (carried != NO_SUBSCRIPTION) carried
        else MessageStore.replySubscriptionIdFor(Channel.SMS, address)
        // Nobody has the chat open, so a reply that fails has to say so itself. It used to fail in
        // silence, with "You: …" left standing in the shade as if it had gone.
        val sent = SmsSender.send(context, address, text, subscriptionId, tellIfFailed = true)

        // Answering a text means you've seen it — don't leave the thread badged as unread.
        MessageStore.markReadForAddress(Channel.SMS, address)

        val sender = Contacts.nameFor(context, address)
        Notifications.showReplied(context, address, notifId, sender, text, messageId = sent)
    }
}
