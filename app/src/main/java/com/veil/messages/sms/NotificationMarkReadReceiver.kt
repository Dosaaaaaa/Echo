package com.veil.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.veil.messages.data.Channel
import com.veil.messages.data.MessageStore
import com.veil.messages.data.SecureStore
import com.veil.messages.util.Notifications

/**
 * Handles the "Mark as read" button on a message notification. Clears the thread's unread
 * state in the encrypted store and dismisses the notification — entirely from the shade,
 * without opening (or unlocking) the app. Never touches the network.
 */
class NotificationMarkReadReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Notifications.ACTION_MARK_READ) return

        val address = intent.getStringExtra(Notifications.EXTRA_ADDRESS) ?: return
        val notifId = intent.getIntExtra(Notifications.EXTRA_NOTIFICATION_ID, address.hashCode())

        SecureStore.init(context)
        MessageStore.load()
        MessageStore.markReadForAddress(Channel.SMS, address)

        NotificationManagerCompat.from(context).cancel(notifId)
    }
}
