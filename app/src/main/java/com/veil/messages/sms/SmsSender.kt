package com.veil.messages.sms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import com.veil.messages.data.Channel
import com.veil.messages.data.Message
import com.veil.messages.data.MessageStore
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.NO_SUBSCRIPTION
import com.veil.messages.util.Notifications

/**
 * Sends a text message through the device radio and reflects its real delivery state
 * (Sending → Sent → Delivered, or Failed) back into the [MessageStore]. Long messages are
 * split into multiple parts automatically. Nothing touches the network.
 *
 * The reports themselves land in [SmsStatusReceiver]; this object's job is only to hand the
 * radio somewhere to send them.
 */
object SmsSender {

    /**
     * Sends [body] to [address], recording the outgoing message immediately, and returns its id.
     * [tellIfFailed] is for a text that goes while nobody is looking at the bubble that would say
     * it didn't.
     */
    fun send(
        context: Context,
        address: String,
        body: String,
        subscriptionId: Int = NO_SUBSCRIPTION,
        tellIfFailed: Boolean = false
    ): String {
        val appCtx = context.applicationContext
        val msgId = MessageStore.addOutgoing(
            Channel.SMS, address, body, MsgStatus.SENDING, subscriptionId
        )
        dispatch(appCtx, address, body, msgId, subscriptionId, tellIfFailed)
        return msgId
    }

    /**
     * Tries a failed message again, in place.
     *
     * The bubble keeps its id and its timestamp rather than becoming a new message at the
     * bottom of the thread: this is the same sentence, sent again, and moving it would tear it
     * out of the exchange it belongs to — and reorder the inbox around a message that was
     * typed hours ago. What changes is the state, which goes back to Sending; the send reports
     * that follow then land on the id that is already on screen.
     */
    fun resend(context: Context, message: Message) {
        val appCtx = context.applicationContext
        val address = MessageStore.conversation(message.conversationId)?.title ?: return
        MessageStore.advanceStatus(message.id, MsgStatus.SENDING)
        dispatch(appCtx, address, message.body, message.id, message.subscriptionId)
    }

    /**
     * Hands one message to the radio, with somewhere to report back for each part.
     *
     * The whole thing is guarded, not just the send: naming a SIM that is no longer in the
     * phone throws out of [smsManager] rather than failing later through a report, and an
     * uncaught throw here would take the app down from the send button. Anything that goes
     * wrong before the radio accepts the message means no report is ever coming, so the
     * message is marked failed on the spot — where the retry can reach it.
     */
    private fun dispatch(
        appCtx: Context,
        address: String,
        body: String,
        msgId: String,
        subscriptionId: Int,
        tellIfFailed: Boolean = false
    ) {
        val tell = address.takeIf { tellIfFailed }
        runCatching {
            val sms = smsManager(appCtx, subscriptionId)
            val parts = sms.divideMessage(body)
            val partCount = parts.size

            val sentIntents = ArrayList<PendingIntent>(partCount)
            val deliveryIntents = ArrayList<PendingIntent>(partCount)
            for (idx in 0 until partCount) {
                sentIntents.add(report(appCtx, SmsStatusReceiver.ACTION_SENT, msgId, idx, partCount, tell))
                deliveryIntents.add(report(appCtx, SmsStatusReceiver.ACTION_DELIVERED, msgId, idx, partCount, tell))
            }
            sms.sendMultipartTextMessage(address, null, parts, sentIntents, deliveryIntents)
        }.onFailure {
            MessageStore.advanceStatus(msgId, MsgStatus.FAILED)
            if (tell != null) Notifications.notifyNotSent(appCtx, tell, msgId)
        }
    }

    /**
     * One PendingIntent for one part's report.
     *
     * Two details here are load-bearing:
     *
     * **The data URI.** PendingIntents are matched on action, data and component — never on
     * extras — so without something unique per message and part, every part of every message
     * in flight would collapse onto one PendingIntent and all but the last report would be
     * addressed to the wrong message. The URI carries no meaning beyond being distinct.
     *
     * **Delivery reports must be mutable.** The platform hands back the status report by
     * *filling in* the PDU on this intent, and `FLAG_IMMUTABLE` is precisely the instruction
     * to ignore a fill-in. Marked immutable, a delivery report arrives empty and unreadable.
     * That is safe to allow here because the intent names this app's own non-exported receiver
     * as an explicit component, so a fill-in cannot redirect it anywhere. A send report carries
     * everything in its result code, so it stays immutable.
     */
    private fun report(
        appCtx: Context,
        action: String,
        msgId: String,
        part: Int,
        partCount: Int,
        tell: String?
    ): PendingIntent {
        val intent = Intent(appCtx, SmsStatusReceiver::class.java).apply {
            setAction(action)
            data = Uri.parse("echo-report://$action/$msgId/$part")
            putExtra(SmsStatusReceiver.EXTRA_MESSAGE_ID, msgId)
            putExtra(SmsStatusReceiver.EXTRA_PART, part)
            putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, partCount)
            putExtra(SmsStatusReceiver.EXTRA_TELL_IF_FAILED, tell)
        }
        val mutability = when {
            action == SmsStatusReceiver.ACTION_SENT -> PendingIntent.FLAG_IMMUTABLE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> PendingIntent.FLAG_MUTABLE
            // FLAG_MUTABLE arrived in S; below it, a PendingIntent is mutable by default.
            else -> 0
        }
        return PendingIntent.getBroadcast(
            appCtx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutability
        )
    }

    /**
     * The radio to send on.
     *
     * With a subscription id we send on that SIM, so a reply goes back down the line the
     * conversation arrived on. The id always came from an incoming message on this phone —
     * Echo never enumerates the SIMs, which is what would cost `READ_PHONE_STATE`. That also
     * means it can go stale, if the SIM it names has since been removed: the send then fails
     * and the message is left with the Resend this session adds, which is the right outcome
     * and needs no permission to reach.
     */
    @Suppress("DEPRECATION")
    private fun smsManager(context: Context, subscriptionId: Int): SmsManager = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val manager = context.getSystemService(SmsManager::class.java)
            if (subscriptionId != NO_SUBSCRIPTION) manager.createForSubscriptionId(subscriptionId)
            else manager
        }
        subscriptionId != NO_SUBSCRIPTION -> SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
        else -> SmsManager.getDefault()
    }
}
