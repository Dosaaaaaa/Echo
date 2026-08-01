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
            .onSuccess { _conversations.value = it.sortedByDescending { c -> c.lastTimestamp } }
    }

    private fun persist(list: List<Conversation>) {
        SecureStore.putString(KEY, json.encodeToString(list))
    }

    fun conversation(id: String): Conversation? = _conversations.value.firstOrNull { it.id == id }

    fun conversationId(channel: Channel, address: String): String =
        channel.name + ":" + address.trim().lowercase()

    /** Records an inbound message (SMS), creating the thread if needed. Arrives unread. */
    fun addIncoming(channel: Channel, address: String, body: String, timestamp: Long) =
        append(channel, address, body, timestamp, incoming = true, status = MsgStatus.NONE, read = false)

    /** Records an outgoing message into an existing thread. Returns the new message id. */
    fun addOutgoing(conversationId: String, body: String, status: MsgStatus = MsgStatus.NONE): String? {
        val convo = conversation(conversationId) ?: return null
        return append(convo.channel, convo.title, body, System.currentTimeMillis(), incoming = false, status = status)
    }

    /** Records an outgoing message to an address, creating the thread if needed. Returns the message id. */
    fun addOutgoing(channel: Channel, address: String, body: String, status: MsgStatus): String =
        append(channel, address, body, System.currentTimeMillis(), incoming = false, status = status)

    /**
     * Bulk-imports many messages in a single pass, persisting only once at the end.
     * Duplicates (same body + timestamp + direction in a thread) are skipped, so it's
     * safe to run repeatedly. Returns how many new messages were added.
     */
    fun importBatch(items: List<ImportItem>): Int {
        synchronized(lock) {
            val map = LinkedHashMap<String, Conversation>()
            _conversations.value.forEach { map[it.id] = it.copy(messages = it.messages.toMutableList()) }
            var added = 0
            for (item in items) {
                val id = conversationId(item.channel, item.address)
                val convo = map[id] ?: Conversation(id, item.address, item.channel, mutableListOf()).also { map[id] = it }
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
                            status = if (item.incoming) MsgStatus.NONE else MsgStatus.SENT
                        )
                    )
                    added++
                }
            }
            if (added > 0) {
                val sorted = map.values.sortedByDescending { it.lastTimestamp }
                _conversations.value = sorted
                persist(sorted)
            }
            return added
        }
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

    /** Updates the delivery status of a single message (used by the SMS send pipeline). */
    fun updateStatus(messageId: String, status: MsgStatus) {
        synchronized(lock) {
            val current = _conversations.value
            var changed = false
            val updated = current.map { convo ->
                val idx = convo.messages.indexOfFirst { it.id == messageId }
                if (idx >= 0) {
                    changed = true
                    val msgs = convo.messages.toMutableList()
                    msgs[idx] = msgs[idx].copy(status = status)
                    convo.copy(messages = msgs)
                } else convo
            }
            if (changed) {
                _conversations.value = updated
                persist(updated)
            }
        }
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
        read: Boolean = true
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
                read = read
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
                current.toMutableList().also { it[idx] = convo.copy(messages = msgs) }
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
