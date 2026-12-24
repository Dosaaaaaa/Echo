package com.veil.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.veil.messages.data.Muted
import com.veil.messages.util.Contacts
import com.veil.messages.util.Notifications

/**
 * Incoming picture messages, which Echo cannot open yet.
 *
 * This used to be an empty body, and that was the worst possible version of not supporting
 * MMS: Echo holds the MMS role, so the platform hands every picture message here and asks no
 * one else. Ignoring it did not mean "MMS is unsupported", it meant the message never happened
 * — no notification, no record, nothing for the recipient to wonder about. Someone sends a
 * photo, it is received by the phone, and it is silently dropped.
 *
 * So until S14 can fetch one, this at least says it arrived and who from. Nothing is downloaded
 * and nothing touches the network: the notification is built entirely from the push header the
 * carrier already delivered.
 */
class MmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Exported, as the role requires, so the action is checked rather than assumed. The
        // permission on the receiver is what keeps other apps out; this is the second lock.
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val pdu = intent.getByteArrayExtra("data") ?: return
        val address = MmsPdu.senderOf(pdu)
        // A number resolves to a name where one is known; an unreadable header still gets a
        // notice, just an anonymous one. Losing the name is a much smaller failure than losing
        // the message.
        val sender = address?.let { Contacts.nameFor(context, it) }
        // Announced even from a number blocked in Echo. A blocked text is kept quietly in Spam,
        // but nothing here is kept at all, so a notice skipped would be a message that never
        // happened. S14 stores picture messages, and can file these with the rest. From someone
        // muted it is still shown, for the same reason, and makes no sound.
        Notifications.notifyMms(context, address, sender, silent = address != null && Muted.isMuted(address))
    }
}
