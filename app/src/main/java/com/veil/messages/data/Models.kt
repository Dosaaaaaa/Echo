package com.veil.messages.data

import kotlinx.serialization.Serializable

/** Where a message came from. Fully offline — SMS over the radio, or locally-composed notes. */
@Serializable
enum class Channel { SMS, LOCAL }

/**
 * Delivery state for an outgoing message. Incoming messages use [NONE].
 *
 * The order matters: [MessageStore.nextStatus] walks a message forward along it, because the
 * radio's reports arrive out of order — the delivery report for part one can land before the
 * sent report for part three, and a plain assignment would flip a Delivered message back to Sent.
 */
@Serializable
enum class MsgStatus { NONE, SENDING, SENT, DELIVERED, FAILED }

/**
 * No SIM recorded — the message predates delivery-state tracking, was written by an importer,
 * or arrived on a phone that told us nothing. Replies to it go out on the system default line.
 *
 * The same value the platform uses (`SubscriptionManager.INVALID_SUBSCRIPTION_ID`), spelled out
 * here so the stores and their tests stay free of Android classes.
 */
const val NO_SUBSCRIPTION = -1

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
    val read: Boolean = true,
    /**
     * Which SIM this message came in on, or went out on. Read straight off the incoming
     * broadcast, which is why it costs no permission — enumerating the phone's SIMs would
     * need `READ_PHONE_STATE`, but the subscription id of a message we were just handed is
     * already ours. [NO_SUBSCRIPTION] when unknown, which is every message written before
     * this existed.
     */
    val subscriptionId: Int = NO_SUBSCRIPTION,
    /** When the network said this reached the other phone. 0 if it never did, or was not asked. */
    val deliveredAt: Long = 0,
    /** Marked to be found again. Only ever known to this phone. */
    val starred: Boolean = false
) {
    /** This message with a report from the radio at [at] taken into account. */
    fun reported(next: MsgStatus, at: Long): Message = copy(
        status = next,
        deliveredAt = when {
            next != MsgStatus.DELIVERED -> 0
            status == MsgStatus.DELIVERED -> deliveredAt
            else -> at
        }
    )

    /**
     * Whether this bubble offers to send itself again. Only a text of your own that the radio
     * said did not go: there is nothing to retry about a message someone sent you, and a local
     * note never went anywhere to begin with.
     */
    val canResend: Boolean
        get() = !incoming && channel == Channel.SMS && status == MsgStatus.FAILED
}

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

    /**
     * The SIM a reply in this thread should go out on: the one the most recent message that
     * named a SIM used. On a dual-SIM phone, answering on the other line means the reply comes
     * from a number the recipient doesn't recognise — and is billed against the wrong plan.
     *
     * Outgoing messages count too, so a thread you started keeps going out on the line you
     * started it on. [NO_SUBSCRIPTION] when nothing here knows, which sends on the system
     * default — the behaviour Echo has always had.
     */
    val replySubscriptionId: Int
        get() = messages.filter { it.subscriptionId != NO_SUBSCRIPTION }
            .maxByOrNull { it.timestamp }
            ?.subscriptionId
            ?: NO_SUBSCRIPTION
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
    val read: Boolean = true,
    val starred: Boolean = false,
    /**
     * When the network was handed it, which is what Echo dates a received text by. The phone goes
     * by when it arrived and keeps this beside it. 0 where there is nothing to say, as for
     * anything sent from here.
     */
    val sentAt: Long = 0
)
