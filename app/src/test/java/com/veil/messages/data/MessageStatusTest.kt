package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two rules that decide what a sent message says about itself: which report wins when
 * several arrive out of order, and which SIM a reply goes out on.
 *
 * Both are ordering problems, which is why they are pinned here rather than trusted. A long
 * message reports eight or more times over a minute or two — once per part as it leaves and
 * again per part as it lands — and the network hands those over in whatever order it likes.
 */
class MessageStatusTest {

    private fun msg(
        status: MsgStatus = MsgStatus.NONE,
        incoming: Boolean = false,
        channel: Channel = Channel.SMS,
        timestamp: Long = 0L,
        subscriptionId: Int = NO_SUBSCRIPTION
    ) = Message(
        id = "m$timestamp",
        conversationId = "SMS:9900012345",
        body = "body",
        timestamp = timestamp,
        incoming = incoming,
        channel = channel,
        status = status,
        subscriptionId = subscriptionId
    )

    // --- nextStatus ------------------------------------------------------------------

    @Test
    fun `an ordinary send walks forward`() {
        var state = MsgStatus.SENDING
        state = MessageStore.nextStatus(state, MsgStatus.SENT)
        assertEquals(MsgStatus.SENT, state)
        state = MessageStore.nextStatus(state, MsgStatus.DELIVERED)
        assertEquals(MsgStatus.DELIVERED, state)
    }

    @Test
    fun `a late sent report cannot undo a delivery`() {
        // Part one is acknowledged by the recipient before part three reports leaving the
        // phone. Assigning the newest report would flip the bubble back to Sent.
        assertEquals(
            MsgStatus.DELIVERED,
            MessageStore.nextStatus(MsgStatus.DELIVERED, MsgStatus.SENT)
        )
    }

    @Test
    fun `a failure anywhere sticks`() {
        assertEquals(MsgStatus.FAILED, MessageStore.nextStatus(MsgStatus.SENDING, MsgStatus.FAILED))
        // One part that never arrived means the message the recipient can read is not the one
        // that was typed, so later parts succeeding must not talk us out of it.
        assertEquals(MsgStatus.FAILED, MessageStore.nextStatus(MsgStatus.FAILED, MsgStatus.SENT))
        assertEquals(MsgStatus.FAILED, MessageStore.nextStatus(MsgStatus.FAILED, MsgStatus.DELIVERED))
    }

    @Test
    fun `a retry starts the story over, including out of failed`() {
        assertEquals(MsgStatus.SENDING, MessageStore.nextStatus(MsgStatus.FAILED, MsgStatus.SENDING))
        assertEquals(MsgStatus.SENDING, MessageStore.nextStatus(MsgStatus.DELIVERED, MsgStatus.SENDING))
    }

    @Test
    fun `every arrival order of one two-part message ends in the same place`() {
        val reports = listOf(MsgStatus.SENT, MsgStatus.SENT, MsgStatus.DELIVERED, MsgStatus.DELIVERED)
        permutations(reports).forEach { order ->
            val end = order.fold(MsgStatus.SENDING) { state, r -> MessageStore.nextStatus(state, r) }
            assertEquals("order $order", MsgStatus.DELIVERED, end)
        }
    }

    @Test
    fun `a failed part wins from any position in the order`() {
        val reports = listOf(MsgStatus.SENT, MsgStatus.FAILED, MsgStatus.DELIVERED)
        permutations(reports).forEach { order ->
            val end = order.fold(MsgStatus.SENDING) { state, r -> MessageStore.nextStatus(state, r) }
            assertEquals("order $order", MsgStatus.FAILED, end)
        }
    }

    // --- canResend -------------------------------------------------------------------

    @Test
    fun `only a text of your own that did not go offers a retry`() {
        assertTrue(msg(status = MsgStatus.FAILED).canResend)
        assertFalse("nothing to retry about a message someone sent you",
            msg(status = MsgStatus.FAILED, incoming = true).canResend)
        assertFalse("a local note never went anywhere",
            msg(status = MsgStatus.FAILED, channel = Channel.LOCAL).canResend)
        listOf(MsgStatus.NONE, MsgStatus.SENDING, MsgStatus.SENT, MsgStatus.DELIVERED).forEach {
            assertFalse("$it should not offer a retry", msg(status = it).canResend)
        }
    }

    // --- replySubscriptionId ---------------------------------------------------------

    private fun convo(vararg messages: Message) =
        Conversation("SMS:9900012345", "+919900012345", Channel.SMS, messages.toMutableList())

    @Test
    fun `a thread with no SIM recorded sends on the default`() {
        assertEquals(NO_SUBSCRIPTION, convo(msg(timestamp = 1), msg(timestamp = 2)).replySubscriptionId)
    }

    @Test
    fun `the reply follows the most recent message that named a SIM`() {
        val thread = convo(
            msg(timestamp = 1, incoming = true, subscriptionId = 1),
            msg(timestamp = 5, incoming = true, subscriptionId = 2)
        )
        assertEquals(2, thread.replySubscriptionId)
    }

    @Test
    fun `messages with no SIM do not blank out one that has it`() {
        // Restored and imported history carries no subscription id. Taking simply the last
        // message would then send the reply on the default line even though the person's last
        // real text arrived on the second SIM.
        val thread = convo(
            msg(timestamp = 1, incoming = true, subscriptionId = 2),
            msg(timestamp = 9)
        )
        assertEquals(2, thread.replySubscriptionId)
    }

    @Test
    fun `a thread you started keeps going out on the line you started it on`() {
        val thread = convo(msg(timestamp = 3, subscriptionId = 1))
        assertEquals(1, thread.replySubscriptionId)
    }

    @Test
    fun `subscription id zero is a real SIM, not an absent one`() {
        // The platform numbers subscriptions from whatever it likes, and 0 is a perfectly
        // ordinary id — the absent value is -1. A truthiness check here would send every
        // reply on SIM 0's thread out on the default line instead.
        assertEquals(0, convo(msg(timestamp = 1, incoming = true, subscriptionId = 0)).replySubscriptionId)
    }

    private fun <T> permutations(items: List<T>): List<List<T>> =
        if (items.size <= 1) listOf(items)
        else items.indices.flatMap { i ->
            permutations(items.filterIndexed { j, _ -> j != i }).map { listOf(items[i]) + it }
        }
}
