package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Telling a text the phone has a copy of from one Echo has never seen.
 *
 * Importing went by the exact time, and the phone does not give a text the time Echo does. A text
 * sent once from Echo and then imported was in the thread twice. The opposite mistake is the worse
 * one, so most of these are about what must still be brought in.
 */
class PhoneImportTest {

    private val anaya = "+919900012345"
    private val noon = 1_766_730_600_000L
    private val second = 1_000L
    private val minute = 60 * second

    private fun kept(body: String, at: Long, incoming: Boolean = false, address: String = anaya): Conversation {
        val id = MessageStore.conversationId(Channel.SMS, address)
        val message = Message("$body-$at-$incoming", id, body, at, incoming, Channel.SMS)
        return Conversation(id, address, Channel.SMS, mutableListOf(message))
    }

    private fun thread(vararg parts: Conversation) =
        listOf(parts.first().copy(messages = parts.flatMap { it.messages }.toMutableList()))

    private fun onPhone(
        body: String, at: Long, incoming: Boolean = false, sentAt: Long = 0, address: String = anaya
    ) = ImportItem(Channel.SMS, address, body, at, incoming, sentAt = sentAt)

    private fun new(current: List<Conversation>, vararg texts: ImportItem) =
        MessageStore.newToEcho(current, texts.toList()).map { it.timestamp }

    @Test
    fun `a text sent from Echo is not brought in again under the phone's time`() {
        assertEquals(
            emptyList<Long>(), new(thread(kept("sounds good", noon)), onPhone("sounds good", noon + 3 * second))
        )
    }

    @Test
    fun `a received text is known by when it was sent, however late it arrived`() {
        // The phone was off all night. The network's time is the only one both of them have.
        val arrived = noon + 480 * minute
        assertEquals(
            emptyList<Long>(),
            new(thread(kept("home?", noon, incoming = true)), onPhone("home?", arrived, incoming = true, sentAt = noon))
        )
    }

    @Test
    fun `two that say the same thing stay two`() {
        val own = onPhone("ok", noon + 2 * second)
        val fromAnotherApp = onPhone("ok", noon + minute)
        assertEquals(listOf(noon + minute), new(thread(kept("ok", noon)), own, fromAnotherApp))
        assertEquals("the phone lists the newest first", listOf(noon + minute), new(thread(kept("ok", noon)), fromAnotherApp, own))
    }

    @Test
    fun `the nearest is the one that is known`() {
        // Sent from another app a minute before the one from here. Either is close enough alone.
        assertEquals(
            listOf(noon - minute),
            new(thread(kept("ok", noon)), onPhone("ok", noon - minute), onPhone("ok", noon + 3 * second))
        )
    }

    @Test
    fun `several alike are each known by their own`() {
        val echo = thread(kept("ok", noon), kept("ok", noon + minute), kept("ok", noon + 2 * minute))
        assertEquals(
            emptyList<Long>(),
            new(
                echo, onPhone("ok", noon + 2 * minute + 4 * second), onPhone("ok", noon + minute + 4 * second),
                onPhone("ok", noon + 4 * second)
            )
        )
    }

    @Test
    fun `other words, another person, the other direction or another day are new`() {
        val echo = thread(kept("ok", noon))
        assertEquals(listOf(noon), new(echo, onPhone("ok.", noon)))
        assertEquals(listOf(noon), new(echo, onPhone("ok", noon, address = "+919900054321")))
        assertEquals(listOf(noon), new(echo, onPhone("ok", noon, incoming = true)))
        assertEquals(listOf(noon + 6 * minute), new(echo, onPhone("ok", noon + 6 * minute)))
    }

    @Test
    fun `the number can be written another way`() {
        assertEquals(
            emptyList<Long>(),
            new(thread(kept("ok", noon)), onPhone("ok", noon + second, address = "099000 12345"))
        )
    }

    @Test
    fun `a text with no date on it is brought in, not tripped over`() {
        assertEquals(listOf(0L), new(thread(kept("ok", noon)), onPhone("ok", 0)))
    }

    @Test
    fun `importing again brings in nothing more`() {
        val echo = thread(kept("ok", noon), kept("home?", noon + minute, incoming = true))
        val phone = listOf(
            onPhone("from before Echo", noon - 9_000 * minute, incoming = true, sentAt = noon - 9_001 * minute),
            onPhone("ok", noon + 3 * second),
            onPhone("ok", noon + 2 * minute),
            onPhone("home?", noon + 40 * minute, incoming = true, sentAt = noon + minute),
            onPhone("hello", noon, address = "VM-ALERTS", incoming = true)
        )

        val first = MessageStore.mergeImports(echo, MessageStore.newToEcho(echo, phone))
        assertEquals(3, first.added)
        assertEquals(5, first.conversations.sumOf { it.messages.size })
        assertTrue(MessageStore.newToEcho(first.conversations, phone).isEmpty())
    }
}
