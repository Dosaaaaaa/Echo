package com.veil.messages.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * What a locked phone's queue turns into once the passcode arrives.
 *
 * The queue is only half the promise. Sealing an arriving text is worth nothing if replaying it
 * lands in the wrong thread, in the wrong order, or twice — and the replay is the one part of
 * this session that runs against a real archive with real messages already in it.
 *
 * These drive [MessageStore] with the archive closed, which is what makes them possible without
 * an Android context: persistence short-circuits on a closed archive, so what is exercised is
 * the merge into the in-memory conversations, which is the part that decides what the user sees.
 */
class SpoolReplayTest {

    private val alice = "+919900012345"

    @Before fun reset() = MessageStore.onLocked()
    @After fun tidy() = MessageStore.onLocked()

    private fun incoming(body: String, at: Long, address: String = alice, sim: Int = NO_SUBSCRIPTION) =
        PendingOp.Incoming(Channel.SMS, address, body, at, sim)

    private fun thread(address: String = alice) =
        MessageStore.conversations.value.firstOrNull {
            it.id == MessageStore.conversationId(Channel.SMS, address)
        }

    @Test
    fun `an arrival replayed while locked lands unread, in its own thread`() {
        MessageStore.replay(incoming("are you free later?", 1_000L))

        val convo = thread()
        assertNotNull("the thread was created", convo)
        assertEquals(1, convo!!.messages.size)
        assertEquals("are you free later?", convo.messages.single().body)
        assertTrue("an arrival is incoming", convo.messages.single().incoming)
        assertFalse("and unread — the phone was locked, nobody saw it", convo.messages.single().read)
        assertEquals("its own arrival time, not the unlock time", 1_000L, convo.messages.single().timestamp)
    }

    @Test
    fun `a burst replays in order and keeps every message`() {
        // The failure this rules out is the one S04 was about, one lock later: three texts
        // arrive while the phone is in a pocket and only the last is still there afterwards.
        listOf("one" to 1_000L, "two" to 2_000L, "three" to 3_000L)
            .forEach { (body, at) -> MessageStore.replay(incoming(body, at)) }

        assertEquals(listOf("one", "two", "three"), thread()!!.messages.map { it.body })
        assertEquals(3, thread()!!.unreadCount)
    }

    @Test
    fun `replaying the same queue twice changes nothing`() {
        // A drain interrupted after applying an entry but before deleting its file replays it.
        // That has to cost a repeat and nothing else, which is what makes the drain safe to
        // restart rather than something that has to complete.
        val ops = listOf(incoming("one", 1_000L), incoming("two", 2_000L))
        ops.forEach { MessageStore.replay(it) }
        ops.forEach { MessageStore.replay(it) }

        assertEquals(2, thread()!!.messages.size)
    }

    @Test
    fun `the SIM a text came in on survives the queue`() {
        // The reason PendingOp carries it: a dual-SIM reply on the wrong line reaches the
        // recipient from a number they do not recognise, and bills the wrong plan.
        MessageStore.replay(incoming("on which line?", 1_000L, sim = 2))
        assertEquals(2, thread()!!.replySubscriptionId)
    }

    @Test
    fun `a message sent from the shade keeps the id its delivery reports name`() {
        // The whole reason the id is minted at send time and carried through the queue. The
        // reports were addressed to it while the phone was still locked, and they can arrive
        // minutes later — after the unlock, into a store that has only just heard of it.
        MessageStore.replay(
            PendingOp.Outgoing("msg-7", Channel.SMS, alice, "on my way", 1_000L, MsgStatus.SENDING)
        )
        MessageStore.replay(PendingOp.Status("msg-7", MsgStatus.DELIVERED, 2_000L))

        val sent = MessageStore.message("msg-7")
        assertNotNull("the id has to survive the queue", sent)
        assertEquals(MsgStatus.DELIVERED, sent!!.status)
        assertFalse(sent.incoming)
        assertTrue("a message you sent is read by definition", sent.read)
    }

    @Test
    fun `reports queued out of order still never walk a message backwards`() {
        // The radio's reports arrive in whatever order the network hands them over, and the
        // queue does not reorder them. nextStatus is what makes that safe, and it has to keep
        // being what makes it safe on the replay path too.
        MessageStore.replay(
            PendingOp.Outgoing("msg-8", Channel.SMS, alice, "hello", 1_000L, MsgStatus.SENDING)
        )
        MessageStore.replay(PendingOp.Status("msg-8", MsgStatus.DELIVERED, 2_000L))
        MessageStore.replay(PendingOp.Status("msg-8", MsgStatus.SENT, 3_000L))

        assertEquals(MsgStatus.DELIVERED, MessageStore.message("msg-8")!!.status)
    }

    @Test
    fun `marking read from the shade reaches the text it was about`() {
        // Two entries whose order is their whole meaning: the arrival has to be filed before
        // the mark-read that followed it, or the read flag lands on nothing.
        MessageStore.replay(incoming("seen it", 1_000L))
        MessageStore.replay(PendingOp.MarkRead(Channel.SMS, alice, 2_000L))

        assertEquals(0, thread()!!.unreadCount)
    }

    @Test
    fun `a queued mark-read matches the same person spelled differently`() {
        // The notification is keyed on the normalised number and the thread may have been
        // created from another spelling — the bug PhoneNumbers.key exists to answer.
        MessageStore.replay(incoming("hello", 1_000L, address = "+919900012345"))
        MessageStore.replay(PendingOp.MarkRead(Channel.SMS, "9900012345", 2_000L))

        assertEquals(0, thread()!!.unreadCount)
    }

    @Test
    fun `a queued arrival merges into a thread that already exists`() {
        MessageStore.replay(incoming("first, before the lock", 1_000L))
        MessageStore.replay(incoming("second, during it", 2_000L, address = "9900012345"))

        assertEquals("one person, one thread", 1, MessageStore.conversations.value.size)
        assertEquals(2, thread()!!.messages.size)
    }

    @Test
    fun `a replay that could not reach the archive says so`() {
        // What the drain keys its deletion on. Persisting is impossible here — these tests run
        // with the archive closed, which is exactly the state where a write must not be
        // reported as having landed — so this is the honest answer, and the queued entry stays
        // on disk because of it.
        assertFalse(
            "a write that went nowhere must not report success",
            MessageStore.replay(incoming("nowhere to put me", 1_000L))
        )
        // The message is still in memory, so the app is correct; it is the durable copy that
        // has not been made, and the spool is what still holds it.
        assertEquals(1, MessageStore.conversations.value.size)
    }

    @Test
    fun `locking drops the conversations from memory`() {
        // The key going away protects the disk; this is what protects the process. A phone
        // showing the passcode screen with the messages still in its heap would be doing the
        // older, weaker thing under a new name.
        MessageStore.replay(incoming("something private", 1_000L))
        assertEquals(1, MessageStore.conversations.value.size)

        MessageStore.onLocked()
        assertEquals(0, MessageStore.conversations.value.size)
    }

    // --- The gap between the key and the messages -----------------------------------------

    @Test
    fun `an open key is not an open archive until the messages have been read`() {
        // Reading a long history takes seconds, on another thread. Anything that wrote in that
        // gap would start threads again from nothing, over records holding years of them.
        ArchiveKey.openWith(ArchiveKey.encodeKeys(ArchiveKey.Keys(RecordStore.newKey(), RecordStore.newNameSalt())))
        assertTrue(ArchiveKey.isOpen)
        assertFalse(MessageStore.isOpen)
        assertEquals(0, MessageStore.importBatch(listOf(ImportItem(Channel.SMS, alice, "hello", 1_000L, true))))
        assertTrue(MessageStore.conversations.value.isEmpty())
    }

    @Test
    fun `closing the archive takes the key with it`() {
        ArchiveKey.openWith(ArchiveKey.encodeKeys(ArchiveKey.Keys(RecordStore.newKey(), RecordStore.newNameSalt())))
        MessageStore.replay(incoming("hello", 1_000L))
        MessageStore.onLocked()
        assertFalse(ArchiveKey.isOpen)
        assertTrue(MessageStore.conversations.value.isEmpty())
    }
}
