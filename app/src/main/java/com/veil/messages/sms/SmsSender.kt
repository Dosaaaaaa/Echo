package com.veil.messages.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.veil.messages.data.Channel
import com.veil.messages.data.MessageStore
import com.veil.messages.data.MsgStatus
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sends a text message through the device radio and reflects its real delivery
 * state (Sending → Sent / Failed) back into the [MessageStore]. Long messages are
 * split into multiple parts automatically. Nothing touches the network.
 */
object SmsSender {

    private const val ACTION_SENT = "com.veil.messages.SMS_SENT"

    /** Sends [body] to [address], recording the outgoing message immediately. */
    fun send(context: Context, address: String, body: String) {
        val appCtx = context.applicationContext
        val msgId = MessageStore.addOutgoing(Channel.SMS, address, body, MsgStatus.SENDING)

        val sms = smsManager(appCtx)
        val parts = sms.divideMessage(body)
        val partCount = parts.size

        val reported = AtomicInteger(0)
        val anyFailed = AtomicBoolean(false)
        val action = "$ACTION_SENT.$msgId"

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (resultCode != Activity.RESULT_OK) anyFailed.set(true)
                if (reported.incrementAndGet() >= partCount) {
                    MessageStore.updateStatus(msgId, if (anyFailed.get()) MsgStatus.FAILED else MsgStatus.SENT)
                    runCatching { appCtx.unregisterReceiver(this) }
                }
            }
        }
        ContextCompat.registerReceiver(
            appCtx, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val sentIntents = ArrayList<PendingIntent>(partCount)
        for (idx in 0 until partCount) {
            sentIntents.add(
                PendingIntent.getBroadcast(
                    appCtx, idx,
                    Intent(action).setPackage(appCtx.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }

        runCatching {
            sms.sendMultipartTextMessage(address, null, parts, sentIntents, null)
        }.onFailure {
            MessageStore.updateStatus(msgId, MsgStatus.FAILED)
            runCatching { appCtx.unregisterReceiver(receiver) }
        }
    }

    @Suppress("DEPRECATION")
    private fun smsManager(context: Context): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            context.getSystemService(SmsManager::class.java)
        else
            SmsManager.getDefault()
}
