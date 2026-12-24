package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Blocking, and the Spam folder it fills.
 *
 * The property everything here protects is that a block *files* a text and never loses one:
 * Spam is worked out from the blocklist each time ([Folders.of]) rather than stored, so blocking
 * moves no message and unblocking puts a thread back exactly as it was. [Blocklist] itself
 * reads a `SecureStore` and so needs a phone; its stored form does not, and is pinned down here.
 */
class BlocklistTest {

    private fun thread(title: String, channel: Channel = Channel.SMS, at: Long = 1L) = Conversation(
        id = MessageStore.conversationId(channel, title),
        title = title,
        channel = channel,
        messages = mutableListOf(
            Message(
                id = "$title-$at", conversationId = MessageStore.conversationId(channel, title),
                body = "hello", timestamp = at, incoming = true, channel = channel
            )
        )
    )

    // --- The stored form ---------------------------------------------------------------

    @Test
    fun `the stored form round trips`() {
        val keys = setOf("9900012345", "vm-alerts", "5551234567")
        assertEquals(keys, decodeKeys(encodeKeys(keys)))
    }

    @Test
    fun `the stored form is a plain JSON list, the shape pins have always used`() {
        assertEquals("[\"5551234567\",\"9900012345\"]", encodeKeys(setOf("9900012345", "5551234567")))
    }

    @Test
    fun `nothing stored, or something unreadable, means nobody is blocked`() {
        // The safe direction: a block only decides where a text is filed, never whether it is
        // kept, so losing the list costs a quieter inbox and never a message.
        assertEquals(emptySet<String>(), decodeKeys(null))
        assertEquals(emptySet<String>(), decodeKeys("not json"))
        assertEquals(emptySet<String>(), decodeKeys("{\"a\":1}"))
    }

    @Test
    fun `an empty key in storage is ignored rather than blocking every unnamed sender`() {
        assertEquals(setOf("9900012345"), decodeKeys("[\"\",\"9900012345\"]"))
    }

    // --- Folders -----------------------------------------------------------------------

    @Test
    fun `with nobody blocked, everything is in the inbox`() {
        val all = listOf(thread("+919900012345"), thread("VM-ALERTS"))
        val folders = Folders.of(all, emptySet())
        assertSame(all, folders.inbox)
        assertTrue(folders.spam.isEmpty())
    }

    @Test
    fun `a block holds whichever way the number is spelled`() {
        val blocked = setOf(PhoneNumbers.key("99000 12345"))
        val folders = Folders.of(listOf(thread("+91 99000 12345"), thread("+15551234567")), blocked)
        assertEquals(listOf("+91 99000 12345"), folders.spam.map { it.title })
        assertEquals(listOf("+15551234567"), folders.inbox.map { it.title })
    }

    @Test
    fun `an alphanumeric sender can be blocked`() {
        val folders = Folders.of(listOf(thread("VM-ALERTS")), setOf(PhoneNumbers.key("vm-alerts")))
        assertEquals(listOf("VM-ALERTS"), folders.spam.map { it.title })
    }

    @Test
    fun `a local note is never spam, whatever it is called`() {
        val note = thread("vm-alerts", channel = Channel.LOCAL)
        val folders = Folders.of(listOf(note), setOf("vm-alerts"))
        assertEquals(listOf(note), folders.inbox)
        assertTrue(folders.spam.isEmpty())
    }

    @Test
    fun `both folders keep the order they were given`() {
        val all = listOf(
            thread("+15550000001", at = 5), thread("+15550000002", at = 4),
            thread("+15550000003", at = 3), thread("+15550000004", at = 2)
        )
        val blocked = setOf(PhoneNumbers.key("+15550000002"), PhoneNumbers.key("+15550000004"))
        val folders = Folders.of(all, blocked)
        assertEquals(listOf("+15550000001", "+15550000003"), folders.inbox.map { it.title })
        assertEquals(listOf("+15550000002", "+15550000004"), folders.spam.map { it.title })
    }

    @Test
    fun `unblocking puts a thread back untouched`() {
        val original = thread("+919900012345")
        val blocked = Folders.of(listOf(original), setOf("9900012345"))
        val unblocked = Folders.of(blocked.spam + blocked.inbox, emptySet())
        assertSame(original, unblocked.inbox.single())
    }

    // --- Who blocked it ----------------------------------------------------------------

    @Test
    fun `Echo's own block is the one reported where both lists hold the number`() {
        val echo = setOf("9900012345")
        val phone = setOf("9900012345", "5551234567")
        assertEquals(BlockedBy.ECHO, BlockedBy.of("+91 99000 12345", echo, phone))
        assertEquals(BlockedBy.PHONE, BlockedBy.of("(555) 123-4567", echo, phone))
        assertNull(BlockedBy.of("+15550000000", echo, phone))
    }

    @Test
    fun `an address with nothing in it is never blocked`() {
        assertNull(BlockedBy.of("   ", setOf(""), setOf("")))
    }

    // --- The archive -------------------------------------------------------------------

    @Test
    fun `an archived thread leaves the inbox and nothing about it changes`() {
        val away = thread("+919900012345")
        val folders = Folders.of(listOf(away, thread("+15551234567")), emptySet(), setOf(away.id))
        assertSame(away, folders.archived.single())
        assertEquals("+15551234567", folders.inbox.single().title)
        assertTrue(folders.spam.isEmpty())
    }

    @Test
    fun `a blocked thread that was archived is in Spam, and only there`() {
        val both = thread("+919900012345")
        val folders = Folders.of(listOf(both), setOf("9900012345"), setOf(both.id))
        assertSame(both, folders.spam.single())
        assertTrue(folders.archived.isEmpty() && folders.inbox.isEmpty())
    }

    @Test
    fun `archiving a texter leaves a local note with the same title alone`() {
        val texter = thread("VM-ALERTS")
        val note = thread("VM-ALERTS", channel = Channel.entries.first { it != Channel.SMS })
        val folders = Folders.of(listOf(texter, note), emptySet(), setOf(texter.id))
        assertSame(note, folders.inbox.single())
    }
}
