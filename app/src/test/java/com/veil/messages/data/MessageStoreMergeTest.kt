package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Threads used to be keyed on the raw address text, so one person could end up with a thread
 * per spelling of their number — messages sent to one, replies landing in the other. These
 * cover the normalised key and the migration that folds already-split threads back together,
 * since that migration rewrites a real user's encrypted store on first launch.
 */
class MessageStoreMergeTest {

    private fun msg(
        convoId: String,
        body: String,
        timestamp: Long,
        incoming: Boolean = true,
        read: Boolean = true
    ) = Message(
        id = "$body-$timestamp",
        conversationId = convoId,
        body = body,
        timestamp = timestamp,
        incoming = incoming,
        channel = Channel.SMS,
        read = read
    )

    private fun convo(id: String, title: String, vararg messages: Message) =
        Conversation(id, title, Channel.SMS, messages.toMutableList())

    @Test
    fun `same number in different formats shares one thread id`() {
        val canonical = MessageStore.conversationId(Channel.SMS, "+919876543210")
        listOf("9876543210", "+91 98765 43210", "098765 43210", "+91-98765-43210").forEach {
            assertEquals("'$it' should resolve to the same thread", canonical,
                MessageStore.conversationId(Channel.SMS, it))
        }
    }

    @Test
    fun `different people keep separate threads`() {
        val a = MessageStore.conversationId(Channel.SMS, "+919876543210")
        val b = MessageStore.conversationId(Channel.SMS, "+919876543211")
        assertFalse(a == b)
    }

    @Test
    fun `alphanumeric senders stay distinct and case-insensitive`() {
        assertEquals(
            MessageStore.conversationId(Channel.SMS, "VM-ALERTS"),
            MessageStore.conversationId(Channel.SMS, "vm-alerts")
        )
        assertFalse(
            MessageStore.conversationId(Channel.SMS, "AD-KBLBNK-S") ==
                MessageStore.conversationId(Channel.SMS, "JX-KBLBNK-S")
        )
    }

    @Test
    fun `split threads merge into one with messages in chronological order`() {
        val old = "SMS:+919876543210"
        val new = "SMS:9876543210"
        val stored = listOf(
            convo(old, "+919876543210", msg(old, "their reply", 300), msg(old, "hi", 100)),
            convo(new, "9876543210", msg(new, "my message", 200, incoming = false))
        )

        val merged = MessageStore.mergeByThreadKey(stored)

        assertEquals(1, merged.size)
        val thread = merged.single()
        assertEquals(listOf("hi", "my message", "their reply"), thread.messages.map { it.body })
        assertTrue("every message points at the surviving thread",
            thread.messages.all { it.conversationId == thread.id })
        assertEquals(MessageStore.conversationId(Channel.SMS, "9876543210"), thread.id)
    }

    @Test
    fun `merge keeps the address carrying a country code`() {
        val bare = "SMS:9876543210"
        val full = "SMS:+919876543210"
        val stored = listOf(
            convo(bare, "9876543210", msg(bare, "older", 100)),
            convo(full, "+919876543210", msg(full, "newer", 200))
        )

        assertEquals("+919876543210", MessageStore.mergeByThreadKey(stored).single().title)
        // Order of the stored threads must not change which address survives.
        assertEquals("+919876543210", MessageStore.mergeByThreadKey(stored.reversed()).single().title)
    }

    @Test
    fun `merging drops messages duplicated across the split threads`() {
        val a = "SMS:+919876543210"
        val b = "SMS:9876543210"
        val stored = listOf(
            convo(a, "+919876543210", msg(a, "same text", 500)),
            convo(b, "9876543210", msg(b, "same text", 500))
        )

        assertEquals(1, MessageStore.mergeByThreadKey(stored).single().messages.size)
    }

    @Test
    fun `merging preserves unread messages`() {
        val a = "SMS:+919876543210"
        val b = "SMS:9876543210"
        val stored = listOf(
            convo(a, "+919876543210", msg(a, "unseen", 200, read = false)),
            convo(b, "9876543210", msg(b, "seen", 100))
        )

        val thread = MessageStore.mergeByThreadKey(stored).single()
        assertEquals(1, thread.unreadCount)
        assertTrue(thread.hasUnread)
    }

    @Test
    fun `already-normalised store is left alone`() {
        val a = MessageStore.conversationId(Channel.SMS, "+919876543210")
        val b = MessageStore.conversationId(Channel.SMS, "+919999900000")
        val stored = listOf(
            convo(a, "+919876543210", msg(a, "one", 100)),
            convo(b, "+919999900000", msg(b, "two", 200))
        )

        val merged = MessageStore.mergeByThreadKey(stored)
        assertEquals(2, merged.size)
        assertEquals(setOf(a, b), merged.map { it.id }.toSet())
    }
}
