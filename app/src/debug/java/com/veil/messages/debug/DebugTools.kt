package com.veil.messages.debug

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.veil.messages.data.ArchiveKey
import com.veil.messages.data.Channel
import com.veil.messages.data.ContactStore
import com.veil.messages.data.Conversation
import com.veil.messages.data.ImportItem
import com.veil.messages.data.MessageStore
import com.veil.messages.data.Muted
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.SecureStore
import com.veil.messages.lock.LockState
import com.veil.messages.sms.MmsPdu
import com.veil.messages.sms.SmsStatusReceiver
import com.veil.messages.util.Contacts
import com.veil.messages.util.Notifications
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Developer-only tools, compiled into debug builds only. `src/release` holds a no-op twin
 * with the same shape, so [com.veil.messages.ui.SettingsScreen] can reference this
 * unconditionally and the seed code can never ship.
 *
 * This exists because the phone Echo is developed against holds real messages that exist
 * nowhere else. Storage and crypto work is exercised here, on fabricated threads in the
 * `.debug` install's own data directory, before it goes anywhere near the real one.
 */
object DebugTools {

    /** Whether developer tools are available in this build. Constant-folded per build type. */
    const val ENABLED = true

    /**
     * Whether this build performs the one-time import of the phone's existing SMS history.
     *
     * **False here on purpose.** The rig exists so that storage and crypto work never meets a
     * real message, and the import would hand the debug install a copy of the phone's whole
     * history the first time permissions are granted — thousands of real texts, in the very
     * store that export, restore and the S07 re-key are about to be tested against. The seed
     * below is what this install is meant to hold.
     *
     * The importer is still reachable by hand from Settings ▸ *Import existing texts*, which
     * is where to exercise it. Flipping this to true works too — nothing records that the
     * import was skipped, so it simply runs on the next launch.
     */
    const val IMPORTS_PHONE_SMS = false

    /**
     * Whether this build files and announces texts arriving live on the radio.
     *
     * **False here, and for the same reason as [IMPORTS_PHONE_SMS].** Echo listens for
     * `SMS_RECEIVED` as well as `SMS_DELIVER`, so that it works before it is made the default
     * app — but that also means the debug install, sitting beside the real one with
     * `RECEIVE_SMS` granted, quietly filed a copy of every text the phone received. A week
     * after the rig was set up it held real bank alerts and a real person's messages, and
     * posted a duplicate notification for each of them.
     *
     * Fixing the history import left this half in place because it is not an import: each
     * message arrives one at a time, looking exactly like the thing the rig is for. So the
     * debug build listens and does nothing, unless it is somehow holding the SMS role — in
     * which case texts have nowhere else to go and dropping them would lose them for real.
     */
    const val RECEIVES_LIVE_SMS = false

    /**
     * Whether the window is marked secure, which keeps it out of screenshots, screen
     * recordings and the recent-apps preview.
     *
     * Not in a debug build. `FLAG_SECURE` blanks the screen for `adb shell screencap` too, and
     * the rig's only other view of the app is the accessibility dump — which says where every
     * node is and nothing about what it looks like. That was enough while the work was about
     * where messages go; it is not enough for work on how the app looks, which can only be
     * checked by looking. This build holds fabricated threads — it never imports the phone's
     * texts unless told to by hand, in Settings — so its screenshots have nothing to give away.
     */
    const val BLOCKS_SCREENSHOTS = false

    private val json = Json { encodeDefaults = true }

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    /**
     * Fills the store with fabricated threads. Deliberately not a uniform sample — it carries
     * the awkward cases the roadmap has to handle, so a feature is tested against them from
     * the first run rather than discovered by a real message months later:
     *
     *  - a one-time code and a bank alert, for the notification copy-code action (S04)
     *  - an alphanumeric short-code sender, which has no digits to normalise on
     *  - the same person under two spellings of their number, which the thread-key merge folds
     *  - a message long enough to be split into several SMS parts, for the segment counter (S05)
     *  - a thread of 120 messages, so the store rewrite (S06) has something with weight
     *
     * Re-running is safe: [MessageStore.importBatch] drops duplicates on body + timestamp +
     * direction. Returns a short summary for the confirmation toast.
     */
    fun seed(): String {
        val now = System.currentTimeMillis()
        val items = ArrayList<ImportItem>()

        fun sms(
            address: String,
            body: String,
            ago: Long,
            incoming: Boolean = true,
            status: MsgStatus? = null
        ) {
            items.add(ImportItem(Channel.SMS, address, body, now - ago, incoming, status))
        }

        // An ordinary back-and-forth, most recent in the inbox, ending on an unread reply.
        sms("+919900012345", "are we still on for tomorrow?", 4 * HOUR)
        sms("+919900012345", "yes — 7pm, same place", 3 * HOUR + 40 * MINUTE, incoming = false)
        // Reactions, the way an iPhone and Google Messages write them. The last quotes something
        // that was never said here, so it has to stay on screen as a text.
        sms("+919900012345", "Liked “yes — 7pm, same place”", 3 * HOUR + 20 * MINUTE)
        sms("+919900012345", "perfect. i'll book it", 3 * HOUR + 10 * MINUTE)
        sms("+919900012345", "you're the best", 2 * HOUR, incoming = false)
        sms("+919900012345", "Reacted 🎉 to “you're the best”", 2 * HOUR - MINUTE)
        sms("+919900012345", "Loved “the photo from Sunday”", HOUR)
        sms("+919900012345", "booked. table for four under my name", 12 * MINUTE)

        // The same person reaching us without a country code. conversationId() keys on the last
        // ten digits, so this must land in the thread above rather than starting a second one.
        sms("9900012345", "one more thing — can you bring the charger", 6 * MINUTE)

        // Outgoing-heavy thread, and a send that never landed. The failed one has to be spelled
        // out: an ImportItem with no status is assumed sent, since that is what the system-SMS
        // importer means by an outgoing message. Without it the rig has nothing to press Resend on.
        sms("+919900067890", "sent you the files", 2 * DAY, incoming = false)
        sms("+919900067890", "got them, thanks", 2 * DAY - 20 * MINUTE)
        sms(
            "+919900067890", "let me know if the second one opens", 26 * HOUR,
            incoming = false, status = MsgStatus.FAILED
        )

        // Alphanumeric sender: no digits to normalise, so it keys on the lowercased text.
        sms("VM-ALERTS", "483920 is your one-time code. It expires in 10 minutes.", 50 * MINUTE)
        sms("VM-ALERTS", "Your OTP is 771204. Do not share it with anyone.", 30 * MINUTE)

        // A code and a link in one body — the extractor must offer both separately.
        sms(
            "HDFC-BK",
            "Rs.2,450.00 debited from a/c ending 4417 on 28-08-26. Ref 908812334. " +
                "Not you? Report at hdfcbank.com/report",
            5 * HOUR
        )

        // Unknown number — no contact will be seeded for this one, so it renders as digits.
        sms("+919900055512", "Hi, is this the right number for the flat viewing?", 20 * HOUR)

        // Long enough to be divided into several parts by the sender.
        sms(
            "+919900067890",
            "Reminder about Saturday: the gate code changed to 4471, parking is on the " +
                "north side only, and the lift is out until Monday so take the stairs at " +
                "the far end. Bring something warm, the hall gets cold after eight.",
            3 * DAY
        )

        // Weight, for the store rewrite. Alternating direction, one every ~11 minutes.
        repeat(120) { i ->
            sms(
                "+919900099999",
                "message ${i + 1} of 120 in the long thread",
                (10 * DAY) - (i * 11 * MINUTE),
                incoming = i % 2 == 0
            )
        }

        val added = MessageStore.importBatch(items)

        val contacts = ContactStore.importMany(
            listOf(
                "Anaya Rao" to "+919900012345",
                "Vikram Shet" to "+919900067890",
                "Long Thread" to "+919900099999"
            )
        )

        return "Seeded $added message(s), $contacts contact(s)"
    }

    /**
     * Walks the newest message you sent back through the radio's reports — leaves the phone,
     * then arrives — without a radio.
     *
     * The reports are the one part of sending that cannot be seen from a unit test and cannot
     * be tried on the rig for free: a real one costs a real text, and on this phone that text
     * would land in the *real* Echo, in the archive the whole rig exists to keep away from.
     * So this broadcasts the same intents the platform does, to the same manifest receiver, by
     * the same route — only the network is missing.
     *
     * `sendOrderedBroadcast` rather than `sendBroadcast` because the result code carries the
     * answer: a plain broadcast arrives with code 0, which the receiver correctly reads as a
     * failure. That is what `PendingIntent.send` does with its own code, and it has to match.
     *
     * The delivery half arrives with no PDU, so it exercises the receiver's fallback rather
     * than a parsed status report — [com.veil.messages.sms.DeliveryReport] covers the codes.
     */
    fun replayReports(context: Context): String {
        val message = MessageStore.conversations.value
            .flatMap { it.messages }
            .filter { !it.incoming && it.channel == Channel.SMS }
            .maxByOrNull { it.timestamp }
            ?: return "Nothing sent to replay — seed first"

        fun report(action: String) {
            val intent = Intent(context.applicationContext, SmsStatusReceiver::class.java).apply {
                setAction(action)
                putExtra(SmsStatusReceiver.EXTRA_MESSAGE_ID, message.id)
                putExtra(SmsStatusReceiver.EXTRA_PART, 0)
                putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, 1)
            }
            context.sendOrderedBroadcast(intent, null, null, null, Activity.RESULT_OK, null, null)
        }

        MessageStore.advanceStatus(message.id, MsgStatus.SENDING)
        report(SmsStatusReceiver.ACTION_SENT)
        // Spaced out so the label can actually be watched moving Sending → Sent → Delivered.
        Handler(Looper.getMainLooper()).postDelayed({ report(SmsStatusReceiver.ACTION_DELIVERED) }, 1_500)

        return "Replaying reports for \"" + message.body.take(28) + "\""
    }

    /**
     * Fabricates one inbound text, filed and announced exactly the way [SmsReceiver] would.
     *
     * The receive path is the one thing the rig cannot try on its own: a real text needs
     * someone to send one, and everything S04 is about only shows up in a *burst* — three in a
     * row from the same person, then a fourth from someone else. Waiting for that to happen by
     * chance is not a test.
     *
     * Repeated taps walk the script below, which is built to reach each case in turn: two
     * ordinary texts (so the notification has to hold both rather than replacing the first),
     * one carrying a one-time code (the copy button), then one from a second sender (the group
     * summary, which needs two unread threads before it has anything to summarise).
     */
    fun fakeIncoming(context: Context): String {
        val script = listOf(
            "+919900012345" to "are you free later?",
            "+919900012345" to "or tomorrow morning works too",
            "+919900012345" to "483920 is your one-time code. It expires in 10 minutes.",
            "VM-ALERTS" to "Your OTP is 771204. Do not share it with anyone."
        )
        val (address, body) = script[fakeIndex++ % script.size]
        // A fresh timestamp every time, so the store's duplicate check never swallows a repeat.
        MessageStore.addIncoming(Channel.SMS, address, body, System.currentTimeMillis())
        // As SmsReceiver does: a blocked or muted number's text is filed, and not announced.
        if (Muted.mayAnnounce(address)) {
            Notifications.notifyMessage(context, address, Contacts.nameFor(context, address), body)
        }
        return "Text from " + address + ": " + body.take(28)
    }

    private var fakeIndex = 0

    /**
     * Locks Echo and then lets four texts arrive into a locked archive, a second and a half
     * apart.
     *
     * The half of S07 a unit test cannot answer. With the archive closed there is no key to
     * write a message with, so each of these is sealed into the spool instead and filed at the
     * next unlock — and what is worth *watching* is that the shade keeps up anyway: a burst
     * from one person has to stay one notification holding all of them, built from what is
     * already on screen rather than from a store that cannot be read. Unlock afterwards and
     * every one of them should be in the inbox, unread, in order, with the right timestamps.
     *
     * Delayed rather than immediate because locking swaps the screen out from under the tap,
     * and because a burst is the case that matters.
     */
    fun fakeIncomingLocked(context: Context): String {
        val script = listOf(
            "+919900012345" to "locked: are you free later?",
            "+919900012345" to "locked: or tomorrow morning works too",
            "+919900012345" to "locked: 483920 is your one-time code. It expires in 10 minutes.",
            "VM-ALERTS" to "locked: Your OTP is 771204. Do not share it with anyone."
        )
        LockState.lock()
        val handler = Handler(Looper.getMainLooper())
        script.forEachIndexed { i, (address, body) ->
            handler.postDelayed({
                MessageStore.addIncoming(Channel.SMS, address, body, System.currentTimeMillis())
                if (Muted.mayAnnounce(address)) {
                    Notifications.notifyMessage(context, address, Contacts.nameFor(context, address), body)
                }
            }, (i + 1) * 1_500L)
        }
        return "Locked. Four texts arriving over the next six seconds"
    }

    /** How much is waiting in the spool to be filed at the next unlock. */
    fun spoolStatus(): String {
        val waiting = SecureStore.spool.size()
        val state = if (ArchiveKey.isOpen) "open" else "locked"
        return if (waiting == 0) "Nothing waiting. The archive is $state."
        else "$waiting entr(y/ies) waiting to be filed. The archive is $state."
    }

    /**
     * Puts the archive key back where S07 found it — 32 bytes in the encrypted preferences,
     * held by nothing but the Keystore — and removes the passcode-wrapped copy.
     *
     * The counterpart of [demoteToOldStore], for the same reason: the re-wrap is the risky
     * half of this session and a unit test can only half-answer it, because what it cannot do
     * is run against a real store on a phone. Afterwards Echo has no passcode; setting one
     * again performs the migration for real, and every record has to still open — they are
     * encrypted under the same data key throughout, which is the entire point of re-wrapping
     * rather than re-keying.
     *
     * Refuses to do anything with the archive locked: there would be no keys to write back.
     */
    fun demoteArchiveKey(): String {
        val keys = ArchiveKey.keys() ?: return "The archive is locked — unlock first"
        val encoder = java.util.Base64.getEncoder()
        val wroteKey = SecureStore.putStringNow(
            ArchiveKey.LEGACY_KEY, encoder.encodeToString(keys.data.encoded)
        )
        val wroteSalt = SecureStore.putStringNow(
            ArchiveKey.LEGACY_NAME_SALT, encoder.encodeToString(keys.nameSalt)
        )
        if (!wroteKey || !wroteSalt) return "Could not write the old key back — nothing changed"

        // Only once both are in place: from here until a passcode is set again, that pair is
        // the only copy of the key. Removing the wrapped blob is also what removes the
        // passcode, since on a protected install the blob is the only record that there is one.
        SecureStore.remove(ArchiveKey.WRAPPED_KEY)
        return "Archive key put back in the preferences, so Echo has no passcode again. " +
            "Lock and set one — the migration runs, and every message must still be there."
    }

    /**
     * Fabricates the WAP push a picture message actually arrives as, and runs it through the
     * same parser [com.veil.messages.sms.MmsReceiver] uses.
     *
     * Not a shortcut straight to the notification: the half worth testing is whether the sender
     * can be read out of the header at all, and a carrier will not send a picture message on
     * request.
     */
    fun fakeMms(context: Context): String {
        val address = "+919900067890"
        val pdu = notificationInd(address + "/TYPE=PLMN")
        val parsed = MmsPdu.senderOf(pdu)
        Notifications.notifyMms(context, parsed, parsed?.let { Contacts.nameFor(context, it) })
        return if (parsed == null) "Header did not parse — posted without a name"
        else "Picture message from " + parsed
    }

    /** An M-Notification.ind with the header fields in the order carriers send them. */
    private fun notificationInd(from: String): ByteArray {
        val out = ArrayList<Byte>()
        fun byte(v: Int) = out.add(v.toByte())
        fun text(s: String) { s.forEach { byte(it.code) }; byte(0) }

        byte(0x8C); byte(0x82)                       // X-Mms-Message-Type = m-notification-ind
        byte(0x98); text("EchoDebugTransaction")     // X-Mms-Transaction-Id
        byte(0x8D); byte(0x90)                       // X-Mms-MMS-Version = 1.0
        byte(0x89); byte(from.length + 2); byte(0x80); text(from)   // From
        byte(0x8A); byte(0x80)                       // X-Mms-Message-Class = personal
        byte(0x8E); byte(0x02); byte(0x1D); byte(0x4C)              // X-Mms-Message-Size
        byte(0x83); text("http://mms.example/echo-debug")           // X-Mms-Content-Location
        return out.toByteArray()
    }

    /**
     * Puts the archive back the way it was before S06 — one JSON blob under
     * `conversations_v1`, no records — so that the next launch runs the migration for real.
     *
     * The migration is the risky half of splitting the store, and it is the half a unit test
     * can only half-answer: `ArchiveMigrationTest` proves the copy is faithful, but not that
     * the copy happens on a phone, in the encrypted preferences, against a store someone has
     * actually been using. Without this the only way to see it run is to have been on the old
     * build yesterday, which is a thing you get exactly one chance at per install.
     *
     * Deliberately not destructive on its own terms: what is written back is what is in the
     * store right now, so the number in the toast is the number the next launch has to come
     * back with. If something does go wrong, *Seed demo data* rebuilds the rig.
     */
    fun demoteToOldStore(): String {
        val conversations = MessageStore.conversations.value
        val blob = json.encodeToString(ListSerializer(Conversation.serializer()), conversations)
        SecureStore.putString(MessageStore.LEGACY_KEY, blob)
        if (SecureStore.getString(MessageStore.LEGACY_KEY) != blob) {
            return "Could not write the old store — nothing changed"
        }
        // Only once the blob is in place: from here until the next launch there is one copy.
        SecureStore.remove(MessageStore.SCHEMA_KEY)
        SecureStore.records.clear()
        val messages = conversations.sumOf { it.messages.size }
        return "$messages message(s) in ${conversations.size} thread(s) put back in the old " +
            "store. Force-stop Echo and reopen — the counts should match."
    }

    /**
     * Puts the preferences back where S08 found them — inside `androidx.security`'s
     * `EncryptedSharedPreferences` — so the next launch runs that migration for real.
     *
     * The counterpart of [demoteToOldStore], and the more nervous of the two: what moves here
     * includes `archive_key_wrapped_v1`, which is the 32 bytes the whole archive hangs off. A
     * unit test can prove the copy is faithful; only a phone can prove it happens against a
     * store that has been lived in, with a Keystore that has opinions.
     *
     * Nothing is cleared until the old store has been written *and read back*, and the running
     * app is switched onto it, so this is a round trip rather than a leap. Afterwards: force-stop,
     * reopen, and every message, contact, pin and draft must still be there — and the passcode
     * must still be the passcode, which is the part worth checking first.
     */
    fun demotePreferences(context: Context): String {
        val moved = SecureStore.demotePreferences(context.applicationContext)
            ?: return "Could not write the old preferences — nothing changed"
        return "$moved preference(s) put back in the old store. Force-stop Echo and reopen — " +
            "the passcode, the messages and the contacts all have to survive the migration."
    }

    /**
     * Empties the message store. Contacts, pins and the passcode are left alone — this is for
     * re-running a migration from a clean slate, not for resetting the whole install.
     */
    fun wipeMessages(): String {
        val ids = MessageStore.conversations.value.map { it.id }
        ids.forEach { MessageStore.deleteConversation(it) }
        return "Deleted ${ids.size} conversation(s)"
    }
}
