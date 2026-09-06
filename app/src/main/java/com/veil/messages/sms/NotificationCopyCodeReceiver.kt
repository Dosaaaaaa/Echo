package com.veil.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.veil.messages.data.MessageStore
import com.veil.messages.data.SecureStore
import com.veil.messages.util.Clip
import com.veil.messages.util.Contacts
import com.veil.messages.util.Notifications

/**
 * Puts a one-time code straight onto the clipboard from the notification shade.
 *
 * Echo, by being the default SMS app and writing nothing to the system SMS provider, is what
 * stops autofill offering that code above the keyboard — so the code has to be read off the
 * screen and typed by hand, which is worse than what the phone did before Echo was installed.
 * This button is the repair, and it deliberately opens nothing: the code is wanted in whatever
 * app is asking for it, so the last thing to do is put Echo's passcode screen in the way.
 *
 * The message stays unread. Copying a code is not the same as having read the text.
 */
class NotificationCopyCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Notifications.ACTION_COPY_CODE) return

        val code = intent.getStringExtra(Notifications.EXTRA_CODE) ?: return
        val address = intent.getStringExtra(Notifications.EXTRA_ADDRESS) ?: return

        SecureStore.init(context)
        MessageStore.load()

        Clip.copy(context, code, code)
        Notifications.showCodeCopied(context, address, Contacts.nameFor(context, address))
    }
}
