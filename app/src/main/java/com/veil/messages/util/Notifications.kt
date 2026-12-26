package com.veil.messages.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.veil.messages.R
import com.veil.messages.data.Archived
import com.veil.messages.data.Blocklist
import com.veil.messages.data.Channel
import com.veil.messages.data.Conversation
import com.veil.messages.data.Folders
import com.veil.messages.data.Message
import com.veil.messages.data.MessageStore
import com.veil.messages.data.Muted
import com.veil.messages.data.NO_SUBSCRIPTION
import com.veil.messages.data.PhoneNumbers
import com.veil.messages.data.QuickReplies
import com.veil.messages.sms.NotificationCopyCodeReceiver
import com.veil.messages.sms.NotificationMarkReadReceiver
import com.veil.messages.sms.NotificationReplyReceiver
import com.veil.messages.ui.Linkify

/**
 * Posts a heads-up notification when a new text arrives. Fully local.
 *
 * ## When the archive is locked, the shade is the store
 *
 * A thread's notification replays the messages the user has not read yet, and until S07 those
 * came straight out of [MessageStore]. Since S07 the archive is closed while Echo is locked,
 * which is exactly when texts arrive — so reading it would give an empty answer and three
 * texts in a row would once again show only the third, which is the bug S04 exists to have
 * fixed.
 *
 * The repair is to ask the component that already holds the answer. Android keeps the
 * notification that is currently on screen, and hands an app back its own through
 * `getActiveNotifications()` — no permission, nothing stored, and nothing readable by anyone
 * who could not already see the shade. So while the archive is locked, what a thread is
 * showing is read out of the shade, added to, and posted again; the same for the summary's
 * counts. When Echo is unlocked the store is the truth, as before.
 */
object Notifications {

    private const val CHANNEL_ID = "echo_messages"

    /** Brand accent (gunmetal; the system lightens it on a dark shade) used to tint the notification icon and actions. */
    private const val ACCENT_COLOR = 0xFF2B323C.toInt()

    /**
     * Ties every message notification into one bundle in the shade, under [SUMMARY_ID].
     * [Int.MIN_VALUE] because a thread's id is the hash of its address and nothing else may
     * collide with the summary.
     */
    private const val GROUP_KEY = "com.veil.messages.MESSAGES"
    private const val SUMMARY_ID = Int.MIN_VALUE

    /**
     * How many unread messages one thread replays into the shade. Enough that a burst of
     * texts is all there, few enough that the shade does not become the conversation.
     */
    private const val MAX_SHADE_MESSAGES = 6

    const val ACTION_REPLY = "com.veil.messages.action.REPLY"
    const val ACTION_MARK_READ = "com.veil.messages.action.MARK_READ"
    const val ACTION_COPY_CODE = "com.veil.messages.action.COPY_CODE"
    const val KEY_REPLY_TEXT = "key_reply_text"
    const val EXTRA_ADDRESS = "extra_address"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    /** Canned text carried by a quick-reply action button (no typing required). */
    const val EXTRA_CANNED_TEXT = "extra_canned_text"
    /** The one-time code a copy button puts on the clipboard. */
    const val EXTRA_CODE = "extra_code"

    /**
     * The SIM the text being replied to came in on.
     *
     * Carried on the notification because the shade's reply button is used with the app
     * locked, and a locked archive has no thread to look the line up in. The subscription id
     * was in the broadcast that delivered the text, so the cheapest place to keep it is on the
     * notification that text produced — no permission, no store, and correct even when the
     * reply happens hours later in a cold process.
     */
    const val EXTRA_SUBSCRIPTION_ID = "extra_subscription_id"

    /** On the "You: …" that confirms a reply: which message it is about. */
    private const val EXTRA_REPLY_ID = "extra_reply_id"

    /** See [takeDownReply]. */
    private const val REPLY_SETTLES_MS = 700L

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, context.getString(R.string.channel_messages),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_messages_description)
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
     * The notification id for a thread, so anything that needs to update or take one down can
     * find it from an address alone.
     *
     * Keyed on [PhoneNumbers.key] rather than on the address text, for the same reason threads
     * themselves are. The carrier delivers "+919900012345" while the stored thread is titled
     * "9900012345", and an id taken from the spelling means the notification an arrival posts
     * is not the one opening the conversation cancels — leaving a shade full of messages the
     * user has already read.
     */
    fun threadId(address: String): Int = PhoneNumbers.key(address).hashCode()

    /**
     * The id of a picture-message notice. Namespaced away from [threadId] on purpose: the
     * notice is about a message Echo could *not* fetch, and it must not take the place of the
     * same person's conversation notification, which is about messages it did.
     */
    internal fun mmsId(address: String): Int = ("mms:" + PhoneNumbers.key(address)).hashCode()

    /** The id of a [notifyNotSent] notice, which stands beside the person's texts and not over them. */
    internal fun unsentId(address: String): Int = ("unsent:" + PhoneNumbers.key(address)).hashCode()

    /**
     * Which messages a thread puts in the shade: the ones the user has not seen, oldest first,
     * capped at [limit].
     *
     * **Unread only, and that is a choice.** The style used to be rebuilt from scratch with a
     * single message each time, so three texts in a row showed only the third and the first two
     * were gone before they were ever read — which is the bug this session exists to fix. The
     * obvious repair is to replay the tail of the conversation, the way most messaging apps do.
     * This replays only what is still unread instead: putting messages someone has already read
     * and dismissed back on their screen is a thing an app with Echo's promises should not do,
     * and the notification is about what you have missed, not about the conversation.
     */
    internal fun shadeMessages(messages: List<Message>, limit: Int = MAX_SHADE_MESSAGES): List<Message> =
        messages.filter { it.incoming && !it.read }.sortedBy { it.timestamp }.takeLast(limit)

    /**
     * The code a notification offers, out of the messages it is showing — the newest one that
     * holds an unambiguous code, which is not always the newest message.
     *
     * Banks routinely split a code across two texts: "483920 is your OTP" and then "Never
     * share this code with anyone". Reading only the message that just arrived would put the
     * copy button on screen and take it away again a second later, which is worse than never
     * having offered it.
     */
    internal fun codeFor(bodies: List<String>): String? =
        bodies.asReversed().firstNotNullOfOrNull(Linkify::code)

    /**
     * Shows an incoming text. [address] is the raw phone number used to reply; [sender] is
     * the display name (or the number) shown to the user. The notification carries an inline
     * direct-reply field, a "Mark as read" button that clears the thread without opening the
     * app, and either a copy-the-code button or a tap-to-send canned reply. A sender that is a
     * name and not a number gets neither kind of reply.
     */
    fun notifyMessage(
        context: Context,
        address: String,
        sender: String,
        body: String,
        subscriptionId: Int = NO_SUBSCRIPTION
    ) {
        val lines = if (MessageStore.isOpen) {
            val stored = MessageStore.conversation(MessageStore.conversationId(Channel.SMS, address))
            shadeMessages(stored?.messages.orEmpty()).map { it.body to it.timestamp }
        } else {
            // Locked: this text is in the spool and unreadable, so what the shade is already
            // showing for this person is the record of the burst it belongs to.
            standingLines(context, address) + (body to System.currentTimeMillis())
        }
        // A caller that has not written to the store yet — or a message already marked read —
        // must still produce a notification about something.
        val shown = if (lines.isEmpty()) listOf(body to System.currentTimeMillis())
        else lines.takeLast(MAX_SHADE_MESSAGES)

        post(
            context, address, sender, shown,
            code = codeFor(shown.map { it.first }), subscriptionId = subscriptionId
        )
        refreshSummary(context, posted = threadId(address) to shown.size)
    }

    /**
     * Announces a picture message Echo cannot open yet.
     *
     * Echo holds the MMS role, which means the platform hands it every incoming picture
     * message and asks no one else. Until S14 it cannot fetch one — so without this the
     * message does not arrive late or badly, it never happened at all. Saying so plainly is
     * the difference between a limitation and a data loss.
     */
    fun notifyMms(context: Context, address: String?, sender: String?, silent: Boolean = false) {
        if (!canPost(context)) return
        ensureChannel(context)

        val title = sender?.let { context.getString(R.string.mms_from, it) }
            ?: context.getString(R.string.mms_unknown_sender)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.mms_unsupported))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.mms_unsupported)))
            .setColor(ACCENT_COLOR)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(silent)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, null))
            // Deliberately outside the group — see [refreshSummary]. A picture message is not
            // one of the conversations the summary counts, and cancelling a summary takes its
            // children with it.
            .build()
        // Keyed on the sender so two picture messages from the same person do not stack up,
        // and on the clock when the header did not say who it was from.
        val id = address?.let(::mmsId) ?: System.currentTimeMillis().toInt()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    /**
     * Says that a text did not go, when whoever wrote it is not looking at the thread. One that was
     * scheduled was written hours ago, and without this a text that failed at eight is found out
     * about at noon. One typed into the shade was written without opening Echo at all.
     *
     * [messageId] is the text it is about, where there is one to name. For a reply, the "You: …"
     * that [showReplied] put up comes down: it said the text had gone, and stood there saying so.
     */
    fun notifyNotSent(context: Context, address: String, messageId: String? = null) {
        if (!canPost(context)) return
        ensureChannel(context)
        if (messageId != null) takeDownReply(context.applicationContext, messageId)
        val id = unsentId(address)
        val open = launchPending(context, id, address)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.unsent_title, Contacts.nameFor(context, address)))
            .setContentText(context.getString(R.string.unsent_body))
            .setColor(ACCENT_COLOR)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // One notice per person: every part of a long text reports its own failure.
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, open))
            // Outside the group, like the MMS notice.
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    /** Takes that notice down once the thread is open, where the bubble says it and can resend. */
    fun clearNotSent(context: Context, address: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(unsentId(address)) }
    }

    /**
     * Takes down the "You: …" of a reply that turned out not to have gone.
     *
     * After a moment, because for half a second after a reply the shade holds on to what it was
     * typed into. The phone can refuse a text faster than that, and taken down at once, "You: …"
     * was gone from Android's list of notifications and still on the screen, where nothing could
     * reach it any more. One that had only just popped up is kept by an open shade either way,
     * until that is closed. And by its message rather than its id, which by then may be showing a
     * newer text or a later reply.
     */
    private fun takeDownReply(context: Context, messageId: String) {
        Handler(Looper.getMainLooper()).postDelayed({
            activeNotifications(context)
                .filter { it.notification.extras.getString(EXTRA_REPLY_ID) == messageId }
                .forEach { NotificationManagerCompat.from(context).cancel(it.id) }
        }, REPLY_SETTLES_MS)
    }

    /**
     * Replaces a notification with a short confirmation once a reply has been handed over. Whether
     * it leaves the phone is not known yet: if it does not, [notifyNotSent] takes this down again.
     */
    fun showReplied(
        context: Context, address: String, notifId: Int, sender: String, replyText: String, messageId: String
    ) {
        if (!canPost(context)) return
        ensureChannel(context)
        val open = launchPending(context, notifId, address)
        val you = Person.Builder().setName(context.getString(R.string.notification_you)).build()
        val style = NotificationCompat.MessagingStyle(you)
            .setConversationTitle(sender)
            .addMessage(replyText, System.currentTimeMillis(), you)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(sender)
            .setContentText(context.getString(R.string.notification_you_said, replyText))
            .setStyle(style)
            .addExtras(Bundle().apply { putString(EXTRA_REPLY_ID, messageId) })
            .setColor(ACCENT_COLOR)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, open))
            // Outside the group, like the MMS notice: replying marks the thread read, which
            // empties the summary, and a summary takes its children down when it goes.
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifId, notification) }
        refreshSummary(context)
    }

    /**
     * Re-posts a thread's notification to confirm the code went to the clipboard.
     *
     * Silent and without the copy button: the code is already copied, and a second tap would
     * only put it there again. The messages stay, because copying a code is not the same as
     * having read the text it came in.
     */
    fun showCodeCopied(context: Context, address: String, sender: String) {
        val lines = if (MessageStore.isOpen) {
            val stored = MessageStore.conversation(MessageStore.conversationId(Channel.SMS, address))
            shadeMessages(stored?.messages.orEmpty()).map { it.body to it.timestamp }
        } else {
            // Copying a code is the one shade action deliberately usable with everything
            // locked, so this is the path it normally takes.
            standingLines(context, address)
        }
        if (lines.isEmpty()) return
        post(
            context, address, sender, lines,
            code = null, subText = context.getString(R.string.notification_code_copied), alertAgain = false
        )
    }

    /**
     * Takes a thread's notification down — on opening the chat, or on marking it read from the
     * shade. Necessary now that a notification replays the unread messages rather than showing
     * one: left standing, it would keep offering messages that have since been read.
     */
    fun clearThread(context: Context, address: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(threadId(address)) }
        refreshSummary(context)
    }

    /**
     * Posts, updates or removes the notification that bundles the threads together.
     *
     * It carries counts and no content — not even a name. Every notification under it already
     * says who it is from, and the summary is the line that stays visible when the group is
     * collapsed, so it is the wrong place to spell out who is texting.
     *
     * It counts the inbox's unread messages, muted threads aside, which is the number the inbox
     * badges show, so the shade and the app never contradict each other. That also means it can outlive the
     * notifications under it — a reboot empties the shade but not the store — and when it does
     * it stands alone as a plain "you have unread messages", which is why it opens Echo when
     * tapped rather than only expanding a group.
     *
     * **It is cancelled only when nothing at all is unread, and that rule is load-bearing.**
     * Cancelling a group summary cancels everything under it — found the hard way on the
     * device, where marking one of two threads read made a picture-message notice standing
     * beside it disappear. So the summary lives for as long as any thread has an unread
     * message in it, even a single one, where Android draws the group as the lone notification
     * anyway; and the only things left in the group are live thread notifications, which by
     * then have all been taken down on their own. Everything that is not a conversation — the
     * MMS notice, the "you replied" confirmation — stays outside the group entirely, so
     * nothing can take it with it.
     *
     * [posted] is a thread notification put up a moment ago, as its id and how many messages it
     * shows: the shade cannot be trusted to know about it yet. See [standingCounts].
     */
    fun refreshSummary(context: Context, posted: Pair<Int, Int>? = null) {
        if (!canPost(context)) return
        val manager = NotificationManagerCompat.from(context)
        // Locked, the store knows of no unread anything — and cancelling the summary would
        // take every thread notification under it down with it, which is the rule this
        // function's comment calls load-bearing. The shade counts itself instead.
        val (messages, threadCount) = if (MessageStore.isOpen) {
            unreadInInbox(
                MessageStore.conversations.value,
                blocked = Blocklist.blocked.value + SystemBlocklist.keys.value,
                archived = Archived.keys.value,
                muted = Muted.keys.value
            )
        } else {
            standingCounts(context, posted)
        }
        if (threadCount == 0) {
            runCatching { manager.cancel(SUMMARY_ID) }
            return
        }
        val summary = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                context.resources.getQuantityString(R.plurals.notification_summary_messages, messages, messages)
            )
            .setContentText(
                context.resources.getQuantityString(
                    R.plurals.notification_summary_threads, threadCount, threadCount
                )
            )
            .setColor(ACCENT_COLOR)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, null))
            .setContentIntent(launchPending(context, SUMMARY_ID))
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            // The children make the noise. Without this the summary posted straight after an
            // arrival alerts a second time, and one text buzzes the phone twice.
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { manager.notify(SUMMARY_ID, summary) }
    }

    /**
     * How many unread messages the inbox is showing, and across how many conversations.
     *
     * The inbox, not the store. A blocked number's texts are stored unread like any other and
     * wait in Spam, so counting the store put up a notification about a number whose block is a
     * promise that it gets none: the next unlock said "3 new messages" over an inbox that was
     * all caught up, and nothing in that inbox could clear it.
     *
     * Archived and muted threads are left out for the same reason. Neither can have a
     * notification of its own standing under the summary, since doing either takes it down.
     */
    internal fun unreadInInbox(
        conversations: List<Conversation>,
        blocked: Set<String>,
        archived: Set<String> = emptySet(),
        muted: Set<String> = emptySet()
    ): Pair<Int, Int> {
        val threads = Folders.of(conversations, blocked, archived).inbox
            .filter { it.hasUnread && PhoneNumbers.key(it.title) !in muted }
        return threads.sumOf { it.unreadCount } to threads.size
    }

    /** Builds and posts one thread's notification from [lines], newest last. */
    private fun post(
        context: Context,
        address: String,
        sender: String,
        lines: List<Pair<String, Long>>,
        code: String?,
        subText: String? = null,
        alertAgain: Boolean = true,
        subscriptionId: Int = NO_SUBSCRIPTION
    ) {
        if (!canPost(context)) return
        ensureChannel(context)

        val notifId = threadId(address)
        val contentPending = launchPending(context, notifId, address)

        // MessagingStyle renders as a true chat bubble in the shade — sender name, message
        // and timestamp laid out like a conversation — which reads far better than a plain
        // title/text notification and expands cleanly for longer texts. Keyed on the same
        // normalised identity as the notification, so the system recognises one person across
        // notifications however the carrier spelled their number this time.
        val them = Person.Builder().setName(sender).setKey(PhoneNumbers.key(address)).build()
        val you = Person.Builder().setName(context.getString(R.string.notification_you)).build()
        // No conversation title, and that is not an omission. Setting one on a one-to-one
        // chat made the shade print the name twice — "Anaya Rao: Anaya Rao" — on the line
        // Android draws for each thread when the group is collapsed, which is the line most
        // often read. The person's name belongs to [them]; the title is what the style is
        // for. ([showReplied] keeps one because its only speaker is "You", so nothing else
        // there would say who was answered.)
        val messagingStyle = NotificationCompat.MessagingStyle(you)
            .setGroupConversation(false)
        lines.forEach { (text, at) -> messagingStyle.addMessage(text, at, them) }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(sender)
            .setContentText(lines.lastOrNull()?.first.orEmpty())
            .setStyle(messagingStyle)
            .setColor(ACCENT_COLOR)
            .setShowWhen(true)
            .setWhen(lines.lastOrNull()?.second ?: System.currentTimeMillis())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, contentPending))
            .setContentIntent(contentPending)
            .setGroup(GROUP_KEY)
            .setOnlyAlertOnce(!alertAgain)
        val answerable = PhoneNumbers.isNumber(address)
        if (answerable) builder.addAction(replyAction(context, address, notifId, subscriptionId))
        builder.addAction(markReadAction(context, address, notifId))

        // A burst of texts is one notification with several messages in it; the count keeps
        // the launcher badge and the collapsed line honest about how many that is.
        if (lines.size > 1) builder.setNumber(lines.size)
        subText?.let(builder::setSubText)

        // The shade only surfaces three action buttons and Reply + Mark as read take two, so
        // there is exactly one left. A one-time code wins it: Echo being the default SMS app
        // is what stopped that code being offered above the keyboard by autofill, so handing
        // it back here is the apology. With no code, the slot goes to a canned reply.
        if (code != null) {
            builder.addAction(copyCodeAction(context, address, notifId, code))
        } else if (answerable) {
            QuickReplies.current().take(1).forEachIndexed { i, text ->
                builder.addAction(cannedAction(context, address, notifId, text, i, subscriptionId))
            }
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    /**
     * What this person's notification is already showing, oldest first.
     *
     * Only used while the archive is locked, where it stands in for the unread messages the
     * store would otherwise supply. Messages attributed to anyone but the sender are dropped —
     * a "you replied" confirmation posts under the same id, and echoing the user's own reply
     * back at them as an unread text would be worse than showing nothing.
     */
    private fun standingLines(context: Context, address: String): List<Pair<String, Long>> {
        val key = PhoneNumbers.key(address)
        val existing = activeNotifications(context).firstOrNull { it.id == threadId(address) }
            ?: return emptyList()
        val style = runCatching {
            NotificationCompat.MessagingStyle
                .extractMessagingStyleFromNotification(existing.notification)
        }.getOrNull() ?: return emptyList()
        return style.messages
            .filter { it.person?.key == key }
            .map { (it.text?.toString() ?: "") to it.timestamp }
            .filter { it.first.isNotEmpty() }
    }

    /**
     * How many unread messages, across how many people, the shade is currently showing.
     *
     * The locked stand-in for counting the store. It counts only the notifications inside the
     * message group, which is what the summary is a summary of — the picture-message notice
     * and the reply confirmation are deliberately outside it and are not conversations.
     */
    private fun standingCounts(context: Context, posted: Pair<Int, Int>?): Pair<Int, Int> {
        val standing = activeNotifications(context)
            .filter { it.id != SUMMARY_ID && NotificationCompat.getGroup(it.notification) == GROUP_KEY }
            .associate { active ->
                active.id to runCatching {
                    NotificationCompat.MessagingStyle
                        .extractMessagingStyleFromNotification(active.notification)
                        ?.messages?.size ?: 1
                }.getOrDefault(1)
            }
        return countStanding(standing, posted)
    }

    /**
     * [standing] with [posted] in it, whether or not the shade has caught up.
     *
     * Posting only queues a notification, and the list read back straight afterwards may not
     * hold it. A text arriving on a locked phone with nothing else standing could then be
     * counted as nothing at all, which cancels the summary, which takes down everything under
     * it: the text's own notification was gone a millisecond after it appeared.
     */
    internal fun countStanding(standing: Map<Int, Int>, posted: Pair<Int, Int>?): Pair<Int, Int> {
        val all = if (posted == null) standing else standing + posted
        return all.values.sum() to all.size
    }

    /**
     * Echo's own notifications, as the system currently holds them. Needs no permission — an
     * app is only ever handed back what it posted itself.
     */
    private fun activeNotifications(context: Context): List<StatusBarNotification> = runCatching {
        context.getSystemService(NotificationManager::class.java)?.activeNotifications?.toList()
    }.getOrNull().orEmpty()

    /**
     * Opens Echo from the shade: in [address]'s conversation, or on the inbox when the notification
     * is about nobody in particular.
     *
     * An Echo that is already open is kept for one person's text, and told whose conversation to
     * show. A tap on "3 new messages" belongs on the inbox, and not on whichever chat was left open,
     * so for that one the open Echo is closed and another starts. It takes clearing the whole task:
     * `MainActivity` is single top, and clearing the top would only bring it forward as it was.
     */
    private fun launchPending(context: Context, requestCode: Int, address: String? = null): PendingIntent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                if (address == null) Intent.FLAG_ACTIVITY_CLEAR_TASK else Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (address != null) putExtra(EXTRA_ADDRESS, address)
        }
        return PendingIntent.getActivity(
            context, requestCode, launch ?: Intent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Redacted stand-in for the locked lock screen: no sender, no message content. */
    private fun publicVersion(context: Context, contentIntent: PendingIntent?): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_public_title))
            .setColor(ACCENT_COLOR)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .apply { contentIntent?.let { setContentIntent(it) } }
            .build()

    private fun replyIntent(
        context: Context,
        address: String,
        notifId: Int,
        requestCode: Int,
        subscriptionId: Int
    ): PendingIntent {
        val intent = Intent(context, NotificationReplyReceiver::class.java).apply {
            action = ACTION_REPLY
            setPackage(context.packageName)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
            putExtra(EXTRA_SUBSCRIPTION_ID, subscriptionId)
        }
        // RemoteInput requires a mutable PendingIntent so the system can inject the typed text.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    private fun replyAction(
        context: Context, address: String, notifId: Int, subscriptionId: Int
    ): NotificationCompat.Action {
        val label = context.getString(R.string.notification_reply)
        val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT).setLabel(label).build()
        return NotificationCompat.Action.Builder(
            R.drawable.ic_notification, label,
            replyIntent(context, address, notifId, requestCode = notifId, subscriptionId = subscriptionId)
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
        return NotificationCompat.Action.Builder(
            R.drawable.ic_notification, context.getString(R.string.notification_mark_read), pending
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
    }

    /**
     * Puts a one-time code on the clipboard without opening Echo. Like Mark as read, this
     * declares no UI so it runs with the app closed and the phone still locked — which is the
     * whole point, since the code is wanted in whatever app is asking for it, not in this one.
     */
    private fun copyCodeAction(
        context: Context, address: String, notifId: Int, code: String
    ): NotificationCompat.Action {
        val intent = Intent(context, NotificationCopyCodeReceiver::class.java).apply {
            action = ACTION_COPY_CODE
            setPackage(context.packageName)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
            putExtra(EXTRA_CODE, code)
        }
        val pending = PendingIntent.getBroadcast(
            // A request code of its own, so this never shares a PendingIntent with Mark as read.
            context, notifId + 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(
            R.drawable.ic_notification, context.getString(R.string.notification_copy_code, code), pending
        ).setShowsUserInterface(false).build()
    }

    private fun cannedAction(
        context: Context, address: String, notifId: Int, text: String, index: Int, subscriptionId: Int
    ): NotificationCompat.Action {
        val intent = Intent(context, NotificationReplyReceiver::class.java).apply {
            action = ACTION_REPLY
            setPackage(context.packageName)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
            putExtra(EXTRA_CANNED_TEXT, text)
            putExtra(EXTRA_SUBSCRIPTION_ID, subscriptionId)
        }
        val pending = PendingIntent.getBroadcast(
            context, notifId + index + 2, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_notification, text, pending).build()
    }
}
