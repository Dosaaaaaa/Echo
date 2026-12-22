package com.veil.messages.data

import com.veil.messages.data.Trash.withStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Deleting, and taking it back. The archive is usually the only copy of these messages, so
 * what is proved here is that a deletion can be undone whole, and that the thing which empties
 * itself takes only what is due.
 */
class TrashTest {

    @get:Rule val temp = TemporaryFolder()

    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_800_000_000_000L

    private fun records() =
        RecordStore(temp.newFolder(), RecordStore.keyOf(ByteArray(32) { 3 }), ByteArray(16) { 9 })

    private val id = MessageStore.conversationId(Channel.SMS, "+919900012345")

    private fun msg(name: String, at: Long, incoming: Boolean = true, status: MsgStatus = MsgStatus.NONE) =
        Message(name, id, "body of $name", at, incoming, Channel.SMS, status, read = !incoming, subscriptionId = 2)

    private fun thread(vararg messages: Message, title: String = "+919900012345") =
        Conversation(id, title, Channel.SMS, messages.toMutableList())

    private fun entry(at: Long, name: String = "x") = Deleted(name, at, thread(msg("m-$name", 1)))

    // --- What goes ----------------------------------------------------------------------

    @Test
    fun `deleting a thread takes all of it and what was half typed`() {
        val whole = thread(msg("a", 1), msg("b", 2))
        val entry = Trash.entryFor(whole, null, "half typed", now)!!
        assertEquals(whole, entry.conversation)
        assertEquals("half typed", entry.draft)
    }

    @Test
    fun `deleting some messages leaves the draft with the thread that stays`() {
        val entry = Trash.entryFor(thread(msg("a", 1), msg("b", 2)), setOf("a"), "half typed", now)!!
        assertEquals(listOf("a"), entry.conversation.messages.map { it.id })
        assertEquals("", entry.draft)
    }

    @Test
    fun `picking out every message is deleting the thread`() {
        assertEquals("kept", Trash.entryFor(thread(msg("a", 1)), setOf("a"), "kept", now)!!.draft)
    }

    @Test
    fun `there is no entry for a deletion that takes nothing`() {
        assertNull(Trash.entryFor(thread(msg("a", 1)), setOf("gone already"), "", now))
        assertNull(Trash.entryFor(thread(), null, "", now))
    }

    // --- What comes back ------------------------------------------------------------------

    @Test
    fun `undoing a deleted thread puts back exactly what was there`() {
        val gone = thread(msg("a", 1), msg("b", 2, incoming = false, status = MsgStatus.DELIVERED))
        assertEquals(listOf(gone), MessageStore.mergeBack(emptyList(), gone))
    }

    @Test
    fun `messages return to their place, ids and all`() {
        val stayed = thread(msg("a", 1), msg("c", 3))
        val back = MessageStore.mergeBack(listOf(stayed), thread(msg("b", 2))).single()
        assertEquals(listOf("a", "b", "c"), back.messages.map { it.id })
        assertEquals(2, back.messages[1].subscriptionId)
    }

    @Test
    fun `a text that arrived since the deletion is still there after the undo`() {
        val since = thread(msg("new", 9), title = "9900012345")
        val back = MessageStore.mergeBack(listOf(since), thread(msg("a", 1))).single()
        assertEquals(listOf("a", "new"), back.messages.map { it.id })
        assertEquals("and the spelling that dials from anywhere wins", "+919900012345", back.title)
    }

    @Test
    fun `a message in both places comes back once`() {
        // Killed between copying it to the trash and removing it from the archive; or brought
        // back by an import, which gives it another id.
        val imported = msg("a", 1).copy(id = "another id")
        assertEquals(1, MessageStore.mergeBack(listOf(thread(msg("a", 1))), thread(msg("a", 1))).single().messages.size)
        assertEquals(1, MessageStore.mergeBack(listOf(thread(imported)), thread(msg("a", 1))).single().messages.size)
    }

    @Test
    fun `other threads are left alone, and the list stays newest first`() {
        val other = Conversation("SMS:other", "other", Channel.SMS, mutableListOf(msg("z", 5)))
        assertEquals(listOf(other.id, id), MessageStore.mergeBack(listOf(other), thread(msg("a", 1))).map { it.id })
    }

    @Test
    fun `a delivery report reaches a message that was deleted before it came`() {
        val sent = Deleted("x", now, thread(msg("a", 1, incoming = false, status = MsgStatus.SENDING), msg("b", 2)))
        val after = sent.withStatus("a", MsgStatus.SENT)
        assertEquals(listOf(MsgStatus.SENT, MsgStatus.NONE), after.conversation.messages.map { it.status })
    }

    // --- Thirty days ------------------------------------------------------------------------

    @Test
    fun `what has had its thirty days is deleted from disk, and nothing sooner`() {
        val store = records()
        Trash.write(store, entry(now - 30 * day, "due"))
        Trash.write(store, entry(now - 30 * day + 1, "last moment"))
        Trash.write(store, entry(now, "fresh"))
        assertEquals(listOf("fresh", "last moment"), Trash.readKept(store, now).map { it.id })
        assertEquals(setOf("fresh", "last moment"), store.readAll().records.keys)
    }

    @Test
    fun `an entry survives the disk whole`() {
        val store = records()
        val entry = Deleted("x", now, thread(msg("a", 1), msg("b", 2, false, MsgStatus.FAILED)), "half typed")
        Trash.write(store, entry)
        assertEquals(entry, Trash.readKept(store, now).single())
    }

    @Test
    fun `a clock set back keeps things rather than losing them`() {
        val store = records()
        Trash.write(store, entry(now + 400 * day))
        assertEquals(1, Trash.readKept(store, now).size)
        assertEquals(30, Trash.daysLeft(now + 400 * day, now))
    }

    @Test
    fun `days left count down to one and never promise a day that is not there`() {
        assertEquals(30, Trash.daysLeft(now, now))
        assertEquals(29, Trash.daysLeft(now - day, now))
        assertEquals(1, Trash.daysLeft(now - 30 * day + 1, now))
        assertTrue(Trash.daysLeft(now - 31 * day, now) == 1)
    }
}
