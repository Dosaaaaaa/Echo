package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What auto-delete may take. It is the only thing in Echo that deletes without a tap, from an
 * archive that is usually the only copy, so nearly everything here is about what it must leave.
 */
class RetentionTest {

    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_800_000_000_000L
    private val alice = "+919900012345"
    private val id = MessageStore.conversationId(Channel.SMS, alice)

    private fun msg(name: String, daysOld: Long, incoming: Boolean = true, read: Boolean = true) =
        Message(name, id, name, now - daysOld * day, incoming, Channel.SMS, read = read)

    private fun thread(vararg messages: Message, title: String = alice) =
        Conversation(MessageStore.conversationId(Channel.SMS, title), title, Channel.SMS, messages.toMutableList())

    private fun due(
        vararg threads: Conversation, policy: RetentionPolicy = RetentionPolicy(everywhere = 30),
        pinned: Set<String> = emptySet(), drafts: Map<String, String> = emptyMap()
    ) = policy.due(threads.toList(), pinned, drafts, now)

    @Test
    fun `nothing goes until someone asks for it`() {
        assertTrue(due(thread(msg("ancient", 9_000)), policy = RetentionPolicy()).isEmpty())
    }

    @Test
    fun `only messages past the age go, and the day itself counts`() {
        val t = thread(msg("31", 31), msg("30", 30), msg("29", 29), msg("sent", 40, incoming = false))
        assertEquals(mapOf(id to setOf("31", "30", "sent")), due(t))
        assertTrue(due(t, policy = RetentionPolicy(everywhere = 365)).isEmpty())
    }

    @Test
    fun `an unread text stays, however old it claims to be`() {
        // The date is the sender's network's. A text stamped 1970 would otherwise go before
        // anyone had seen it.
        val t = thread(Message("1970", id, "x", 0L, true, Channel.SMS, read = false), msg("read", 40))
        assertEquals(mapOf(id to setOf("read")), due(t))
    }

    @Test
    fun `pinned threads and half-typed replies are left alone`() {
        val t = thread(msg("old", 400))
        assertTrue(due(t, pinned = setOf(PhoneNumbers.key(alice))).isEmpty())
        assertTrue(due(t, drafts = mapOf(id to "I was about to say")).isEmpty())
        assertEquals("a blank draft is no draft", 1, due(t, drafts = mapOf(id to " ")).size)
    }

    @Test
    fun `a thread's own choice wins, both ways`() {
        val t = thread(msg("old", 40))
        assertTrue(due(t, policy = RetentionPolicy(30).withThread(id, KeepFor.FOREVER)).isEmpty())
        assertEquals(1, due(t, policy = RetentionPolicy().withThread(id, KeepFor.MONTH)).size)
        val back = RetentionPolicy(30).withThread(id, KeepFor.FOREVER).withThread(id, null)
        assertEquals("and can be given up again", 1, due(t, policy = back).size)
    }

    @Test
    fun `a message dated in the future stays`() {
        assertTrue(due(thread(msg("tomorrow", -1))).isEmpty())
    }

    @Test
    fun `the setting survives storage, and anything unreadable keeps everything`() {
        val policy = RetentionPolicy(365).withThread(id, KeepFor.MONTH)
        assertEquals(policy, RetentionPolicy.decode(policy.encode()))
        listOf(null, "", "not json", "{\"everywhere\":\"soon\"}").forEach {
            assertEquals(RetentionPolicy(), RetentionPolicy.decode(it))
        }
        val unknown = RetentionPolicy.decode("{\"everywhere\":7}")
        assertTrue("a choice this build does not know", due(thread(msg("old", 400)), policy = unknown).isEmpty())
    }
}
