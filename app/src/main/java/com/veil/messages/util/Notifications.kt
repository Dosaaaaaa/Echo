package com.veil.messages.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.veil.messages.R
import com.veil.messages.data.QuickReplies
import com.veil.messages.sms.NotificationMarkReadReceiver
import com.veil.messages.sms.NotificationReplyReceiver

/** Posts a heads-up notification when a new text arrives. Fully local. */
object Notifications {

    private const val CHANNEL_ID = "echo_messages"

    /** Brand accent (iMessage blue) used to tint the notification icon and actions. */
    private const val ACCENT_COLOR = 0xFF0A84FF.toInt()

    const val ACTION_REPLY = "com.veil.messages.action.REPLY"
    const val ACTION_MARK_READ = "com.veil.messages.action.MARK_READ"
    const val KEY_REPLY_TEXT = "key_reply_text"
    const val EXTRA_ADDRESS = "extra_address"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    /** Canned text carried by a quick-reply action button (no typing required). */
    const val EXTRA_CANNED_TEXT = "extra_canned_text"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Messages", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "New text messages"
                // On a locked lock screen only the redacted public version shows —
                // no sender, no message text.
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Shows an incoming text. [address] is the raw phone number used to reply; [sender] is
     * the display name (or the number) shown to the user. The notification carries an inline
     * direct-reply field, a "Mark as read" button that clears the thread without opening the
     * app, and a tap-to-send canned reply.
     */
    fun notifyMessage(context: Context, address: String, sender: String, body: String) {
        if (!canPost(context)) return
        ensureChannel(context)

        val notifId = address.hashCode()

        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP }
        val contentPending = PendingIntent.getActivity(
            context, notifId, launch ?: Intent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // MessagingStyle renders as a true chat bubble in the shade — sender name, message
        // and timestamp laid out like a conversation — which reads far better than a plain
        // title/text notification and expands cleanly for longer texts.
        val them = Person.Builder().setName(sender).build()
        val messagingStyle = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
            .setConversationTitle(sender)
            .addMessage(body, System.currentTimeMillis(), them)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(sender)
            .setContentText(body)
            .setStyle(messagingStyle)
            .setColor(ACCENT_COLOR)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, contentPending))
            .setContentIntent(contentPending)
            .addAction(replyAction(context, address, notifId))
            .addAction(markReadAction(context, address, notifId))

        // The shade only surfaces three action buttons, and Reply + Mark as read take two —
        // so a single canned quick-reply rides along as the third.
        QuickReplies.current().take(1).forEachIndexed { i, text ->
            builder.addAction(cannedAction(context, address, notifId, text, i))
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    /** Replaces a notification with a short confirmation once a reply has been sent. */
    fun showReplied(context: Context, notifId: Int, sender: String, replyText: String) {
        if (!canPost(context)) return
        ensureChannel(context)
        val you = Person.Builder().setName("You").build()
        val style = NotificationCompat.MessagingStyle(you)
            .setConversationTitle(sender)
            .addMessage(replyText, System.currentTimeMillis(), you)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(sender)
            .setContentText("You: $replyText")
            .setStyle(style)
            .setColor(ACCENT_COLOR)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, null))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifId, notification) }
    }

    /** Redacted stand-in for the locked lock screen: no sender, no message content. */
    private fun publicVersion(context: Context, contentIntent: PendingIntent?): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("New message")
            .setColor(ACCENT_COLOR)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .apply { contentIntent?.let { setContentIntent(it) } }
            .build()

    private fun replyIntent(context: Context, address: String, notifId: Int, requestCode: Int): PendingIntent {
        val intent = Intent(context, NotificationReplyReceiver::class.java).apply {
            action = ACTION_REPLY
            setPackage(context.packageName)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        // RemoteInput requires a mutable PendingIntent so the system can inject the typed text.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    private fun replyAction(context: Context, address: String, notifId: Int): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT).setLabel("Reply").build()
        return NotificationCompat.Action.Builder(
            R.drawable.ic_notification, "Reply",
            replyIntent(context, address, notifId, requestCode = notifId)
        ).addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()
    }

    /**
     * Clears the thread's unread state straight from the shade — no app launch, no unlock.
     * Immutable (nothing is injected into it) and flagged as a background action so the
     * system doesn't expect a UI, which is what lets it run with the app closed.
     */
    private fun markReadAction(context: Context, address: String, notifId: Int): NotificationCompat.Action {
        val intent = Intent(context, NotificationMarkReadReceiver::class.java).apply {
            action = ACTION_MARK_READ
            setPackage(context.packageName)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        val pending = PendingIntent.getBroadcast(
            context, notifId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_notification, "Mark as read", pending)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
    }

    private fun cannedAction(
        context: Context, address: String, notifId: Int, text: String, index: Int
    ): NotificationCompat.Action {
        val intent = Intent(context, NotificationReplyReceiver::class.java).apply {
            action = ACTION_REPLY
            setPackage(context.packageName)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
            putExtra(EXTRA_CANNED_TEXT, text)
        }
        val pending = PendingIntent.getBroadcast(
            context, notifId + index + 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_notification, text, pending).build()
    }
}
