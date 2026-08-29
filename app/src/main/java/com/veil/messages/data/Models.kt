package com.veil.messages.data

import kotlinx.serialization.Serializable

/** Where a message came from. Fully offline — SMS over the radio, or locally-composed notes. */
@Serializable
enum class Channel { SMS, LOCAL }

/** Delivery state for an outgoing message. Incoming messages use [NONE]. */
@Serializable
enum class MsgStatus { NONE, SENDING, SENT, DELIVERED, FAILED }

@Serializable
data class Message(
    val id: String,
    val conversationId: String,
    val body: String,
    val timestamp: Long,
    val incoming: Boolean,
    val channel: Channel,
    val status: MsgStatus = MsgStatus.NONE,
    // Whether the user has seen this message. Outgoing messages are always read; incoming
    // ones start unread when they arrive live. Defaults to true so older stored messages
    // (and imported history) don't all show up as unread.
    val read: Boolean = true
)

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val channel: Channel,
    val messages: MutableList<Message> = mutableListOf()
) {
    val lastMessage: Message? get() = messages.maxByOrNull { it.timestamp }
    val lastTimestamp: Long get() = lastMessage?.timestamp ?: 0L

    /** How many incoming messages in this thread the user hasn't seen yet. */
    val unreadCount: Int get() = messages.count { it.incoming && !it.read }
    val hasUnread: Boolean get() = unreadCount > 0
}

/** A message destined for [MessageStore.importBatch] (e.g. from the system SMS provider). */
data class ImportItem(
    val channel: Channel,
    val address: String,
    val body: String,
    val timestamp: Long,
    val incoming: Boolean,
    /**
     * Delivery state to preserve, for a source that knows it — a restored backup does.
     * Null keeps the behaviour the system-SMS importer has always had: an outgoing message
     * it finds in the provider was, by definition, sent.
     */
    val status: MsgStatus? = null,
    /** Whether the user had already seen it. The SMS importer leaves history read. */
    val read: Boolean = true
)
