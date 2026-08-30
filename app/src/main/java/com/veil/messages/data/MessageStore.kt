package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * In-memory + encrypted-on-disk repository of all conversations. Safe to call
 * from the UI thread, a coroutine, or a BroadcastReceiver — writes are synchronized
 * and persisted to [SecureStore] as encrypted JSON. Every mutation produces fresh
 * immutable objects so Compose reliably recomposes.
 */
object MessageStore {

    private const val KEY = "conversations_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val lock = Any()

    fun load() {
        val raw = SecureStore.getString(KEY) ?: return
        runCatching { json.decodeFromString<List<Conversation>>(raw) }
            .onSuccess { stored ->
                val merged = mergeByThreadKey(stored)
                val sorted = merged.sortedByDescending { it.lastTimestamp }
                _conversations.value = sorted
                // Threads used to be keyed on the raw address text, so one person could end up
                // with a thread per spelling of their number. Write the merge back once rather
                // than re-doing it on every launch.
                val wasSplit = merged.size != stored.size ||
                    stored.any { it.id != conversationId(it.channel, it.title) }
                if (wasSplit) persist(sorted)
            }
    }

    /**
     * Collapses threads that resolve to the same person into one, for stores written before
     * thread ids were normalised. Messages are combined (dropping duplicates), re-pointed at
     * the surviving thread and put back in chronological order.
     */
    internal fun mergeByThreadKey(stored: List<Conversation>): List<Conversation> {
        val byKey = LinkedHashMap<String, Conversation>()
        // Oldest first, so the thread the user has had longest keeps its place in the list.
        for (convo in stored.sortedBy { it.lastTimestamp }) {
            val id = conversationId(convo.channel, convo.title)
            val existing = byKey[id]
            byKey[id] = if (existing == null) {
                convo.copy(id = id, messages = convo.messages.toMutableList())
            } else {
                val combined = existing.messages.toMutableList()
                convo.messages.forEach { m ->
                    val duplicate = combined.any {
                        it.body == m.body && it.timestamp == m.timestamp && it.incoming == m.incoming
                    }
                    if (!duplicate) combined.add(m)
                }
                existing.copy(title = preferredAddress(existing.title, convo.title), messages = combined)
            }
        }
        return byKey.values.map { convo ->
            val messages = convo.messages
                .map { if (it.conversationId == convo.id) it else it.copy(conversationId = convo.id) }
                .sortedBy { it.timestamp }
                .toMutableList()
            convo.copy(messages = messages)
        }
    }

    /**
     * Between two spellings of one number, the one carrying more digits wins — it's the form
     * that still dials correctly from anywhere, since the shorter one is usually missing a
     * country code. This is the address replies are sent to, so it's worth keeping the good one.
     */
    private fun preferredAddress(current: String, candidate: String): String =
        if (PhoneNumbers.digits(candidate).length > PhoneNumbers.digits(current).length) candidate else current

    private fun persist(list: List<Conversation>) {
        SecureStore.putString(KEY, json.encodeToString(list))
    }

    fun conversation(id: String): Conversation? = _conversations.value.firstOrNull { it.id == id }

    /**
     * The identity of a thread. Keyed on the *normalised* number, not the raw text: the same
     * person reaches us as "+919876543210" from the carrier and as "9876543210" from the address
     * book, and keying on the spelling gave them one thread per format — outgoing messages landed
     * in one, their replies in the other. [PhoneNumbers.key] collapses both to the same identity
     * and leaves alphanumeric senders ("VM-ALERTS") on their text.
     */
    fun conversationId(channel: Channel, address: String): String =
        channel.name + ":" + PhoneNumbers.key(address)

    /** Records an inbound message (SMS), creating the thread if needed. Arrives unread. */
    fun addIncoming(
        channel: Channel,
        address: String,
        body: String,
        timestamp: Long,
        subscriptionId: Int = NO_SUBSCRIPTION
    ) = append(
        channel, address, body, timestamp,
        incoming = true, status = MsgStatus.NONE, read = false, subscriptionId = subscriptionId
    )

    /** Records an outgoing message into an existing thread. Returns the new message id. */
    fun addOutgoing(conversationId: String, body: String, status: MsgStatus = MsgStatus.NONE): String? {
        val convo = conversation(conversationId) ?: return null
        return append(convo.channel, convo.title, body, System.currentTimeMillis(), incoming = false, status = status)
    }

    /** Records an outgoing message to an address, creating the thread if needed. Returns the message id. */
    fun addOutgoing(
        channel: Channel,
        address: String,
        body: String,
        status: MsgStatus,
        subscriptionId: Int = NO_SUBSCRIPTION
    ): String = append(
        channel, address, body, System.currentTimeMillis(),
        incoming = false, status = status, subscriptionId = subscriptionId
    )

    /** The message with this id, wherever it lives. Used by the send pipeline to retry one. */
    fun message(messageId: String): Message? =
        _conversations.value.firstNotNullOfOrNull { convo ->
            convo.messages.firstOrNull { it.id == messageId }
        }

    /**
     * Bulk-imports many messages in a single pass, persisting only once at the end.
     * Duplicates (same body + timestamp + direction in a thread) are skipped, so it's
     * safe to run repeatedly. Returns how many new messages were added.
     */
    fun importBatch(items: List<ImportItem>): Int {
        synchronized(lock) {
            val result = mergeImports(_conversations.value, items)
            if (result.added > 0) {
                _conversations.value = result.conversations
                persist(result.conversations)
            }
            return result.added
        }
    }

    /** The outcome of [mergeImports]: the combined threads, and how many messages were new. */
    internal data class MergeResult(val conversations: List<Conversation>, val added: Int)

    /**
     * The merge behind [importBatch], as a pure function so it can be exercised without a
     * `SecureStore` — which needs an Android context and so is out of reach of a unit test.
     * Restoring a backup runs through here too, and that writes to a store holding the only
     * copy of someone's history, so it is worth being able to prove what it does.
     *
     * Never destructive: existing threads and messages are carried over untouched, and an
     * incoming item is dropped when the same body, timestamp and direction is already
     * present in its thread. Running the same import twice therefore changes nothing.
     */
    internal fun mergeImports(current: List<Conversation>, items: List<ImportItem>): MergeResult {
        val map = LinkedHashMap<String, Conversation>()
        current.forEach { map[it.id] = it.copy(messages = it.messages.toMutableList()) }
        var added = 0
        for (item in items) {
            val id = conversationId(item.channel, item.address)
            val existing = map[id]
            // copy() shares the same messages list, so appending below still lands in the map.
            val convo = when {
                existing == null ->
                    Conversation(id, item.address, item.channel, mutableListOf()).also { map[id] = it }
                preferredAddress(existing.title, item.address) != existing.title ->
                    existing.copy(title = item.address).also { map[id] = it }
                else -> existing
            }
            val isDuplicate = convo.messages.any {
                it.body == item.body && it.timestamp == item.timestamp && it.incoming == item.incoming
            }
            if (!isDuplicate) {
                convo.messages.add(
                    Message(
                        id = UUID.randomUUID().toString(),
                        conversationId = id,
                        body = item.body,
                        timestamp = item.timestamp,
                        incoming = item.incoming,
                        channel = item.channel,
                        // A restored message carries its own delivery state and read flag.
                        // The SMS importer supplies neither, and keeps the old behaviour:
                        // anything it has already sent is, by definition, sent.
                        status = item.status ?: if (item.incoming) MsgStatus.NONE else MsgStatus.SENT,
                        read = item.read
                    )
                )
                added++
            }
        }
        return MergeResult(map.values.sortedByDescending { it.lastTimestamp }, added)
    }

    /** Permanently removes an entire conversation (and all its messages) from the encrypted store. */
    fun deleteConversation(conversationId: String) {
        synchronized(lock) {
            val current = _conversations.value
            val updated = current.filterNot { it.id == conversationId }
            if (updated.size != current.size) {
                _conversations.value = updated
                persist(updated)
            }
        }
    }

    /**
     * Permanently removes a single message. If it was the last message in its thread,
     * the now-empty conversation is removed too. Returns true if anything changed.
     */
    fun deleteMessage(conversationId: String, messageId: String): Boolean {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
            if (idx < 0) return false
            val convo = current[idx]
            val remaining = convo.messages.filterNot { it.id == messageId }
            if (remaining.size == convo.messages.size) return false
            val updated = current.toMutableList()
            if (remaining.isEmpty()) {
                updated.removeAt(idx)
            } else {
                updated[idx] = convo.copy(messages = remaining.toMutableList())
            }
            val sorted = updated.sortedByDescending { it.lastTimestamp }
            _conversations.value = sorted
            persist(sorted)
            return true
        }
    }

    /**
     * Records what the radio just said about a message, without ever walking its state
     * backwards. Called once per part per report, from [com.veil.messages.sms.SmsStatusReceiver].
     *
     * See [nextStatus] for why this is not a plain assignment.
     */
    fun advanceStatus(messageId: String, reported: MsgStatus) {
        synchronized(lock) {
            val current = _conversations.value
            var changed = false
            val updated = current.map { convo ->
                val idx = convo.messages.indexOfFirst { it.id == messageId }
                if (idx < 0) return@map convo
                val next = nextStatus(convo.messages[idx].status, reported)
                if (next == convo.messages[idx].status) return@map convo
                changed = true
                val msgs = convo.messages.toMutableList()
                msgs[idx] = msgs[idx].copy(status = next)
                convo.copy(messages = msgs)
            }
            if (changed) {
                _conversations.value = updated
                persist(updated)
            }
        }
    }

    /**
     * Which state a message ends up in when the radio reports [reported] about a message
     * currently showing [current].
     *
     * A long message is sent as several parts and each one reports separately, twice — once
     * when it leaves the phone and again when the recipient's handset acknowledges it. Those
     * eight or so broadcasts arrive in whatever order the network hands them over, so simply
     * assigning the newest one lets part three's "sent" overwrite part one's "delivered", and
     * the bubble flickers backwards. Hence:
     *
     *  - **A failure anywhere wins.** One part that never arrived means the message the
     *    recipient can read is not the message that was typed. Saying "Sent" would be a lie.
     *  - **A retry wins too.** [MsgStatus.SENDING] is only ever reported by the user pressing
     *    resend, which deliberately starts the story over — including out of Failed.
     *  - **Otherwise the state only ever moves forward** along the enum's order.
     */
    internal fun nextStatus(current: MsgStatus, reported: MsgStatus): MsgStatus = when {
        reported == MsgStatus.SENDING -> MsgStatus.SENDING
        reported == MsgStatus.FAILED || current == MsgStatus.FAILED -> MsgStatus.FAILED
        else -> maxOf(current, reported)
    }

    /**
     * Marks every incoming message in a thread as read. Called when the user opens the chat.
     * Returns true if anything changed (so callers can avoid a needless persist/recompose).
     */
    fun markRead(conversationId: String): Boolean {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
            if (idx < 0) return false
            val convo = current[idx]
            if (!convo.hasUnread) return false
            val msgs = convo.messages.map { if (it.incoming && !it.read) it.copy(read = true) else it }
            val updated = current.toMutableList()
            updated[idx] = convo.copy(messages = msgs.toMutableList())
            _conversations.value = updated
            persist(updated)
            return true
        }
    }

    /**
     * Marks the thread for [address] as read. Used by the notification's "Mark as read"
     * action, where the sender's number is all we have. Falls back to a normalised number
     * match in case the stored thread was created from a differently-formatted address.
     */
    fun markReadForAddress(channel: Channel, address: String): Boolean {
        val exact = conversationId(channel, address)
        if (conversation(exact) != null) return markRead(exact)
        val match = _conversations.value.firstOrNull {
            it.channel == channel && PhoneNumbers.matches(it.title, address)
        } ?: return false
        return markRead(match.id)
    }

    /**
     * The SIM a reply to [address] should go out on. Used by the notification's reply field,
     * where the sender's number is all we have. Same fallback as [markReadForAddress]: an exact
     * thread first, then any thread that resolves to the same person.
     */
    fun replySubscriptionIdFor(channel: Channel, address: String): Int {
        val convo = conversation(conversationId(channel, address))
            ?: _conversations.value.firstOrNull {
                it.channel == channel && PhoneNumbers.matches(it.title, address)
            }
        return convo?.replySubscriptionId ?: NO_SUBSCRIPTION
    }

    /**
     * Marks a thread as unread by un-reading its most recent incoming message, so the
     * blue dot reappears. No-op if the thread has no incoming messages. Returns true if changed.
     */
    fun markUnread(conversationId: String): Boolean {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
            if (idx < 0) return false
            val convo = current[idx]
            val lastIncoming = convo.messages.filter { it.incoming }.maxByOrNull { it.timestamp } ?: return false
            if (!lastIncoming.read) return false
            val msgs = convo.messages.map { if (it.id == lastIncoming.id) it.copy(read = false) else it }
            val updated = current.toMutableList()
            updated[idx] = convo.copy(messages = msgs.toMutableList())
            _conversations.value = updated
            persist(updated)
            return true
        }
    }

    private fun append(
        channel: Channel,
        address: String,
        body: String,
        timestamp: Long,
        incoming: Boolean,
        status: MsgStatus,
        read: Boolean = true,
        subscriptionId: Int = NO_SUBSCRIPTION
    ): String {
        synchronized(lock) {
            val id = conversationId(channel, address)
            val msg = Message(
                id = UUID.randomUUID().toString(),
                conversationId = id,
                body = body,
                timestamp = timestamp,
                incoming = incoming,
                channel = channel,
                status = status,
                read = read,
                subscriptionId = subscriptionId
            )
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == id }
            val updated: List<Conversation> = if (idx >= 0) {
                val convo = current[idx]
                val isDuplicate = convo.messages.any {
                    it.body == body && it.timestamp == timestamp && it.incoming == incoming
                }
                if (isDuplicate) return msg.id
                val msgs = (convo.messages + msg).toMutableList()
                // A thread first created from a bare number upgrades to the full international
                // form the moment the carrier delivers one.
                val title = preferredAddress(convo.title, address)
                current.toMutableList().also { it[idx] = convo.copy(title = title, messages = msgs) }
            } else {
                current + Conversation(id, address, channel, mutableListOf(msg))
            }
            val sorted = updated.sortedByDescending { it.lastTimestamp }
            _conversations.value = sorted
            persist(sorted)
            return msg.id
        }
    }
}
