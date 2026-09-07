package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The write-only mailbox a locked Echo puts arriving texts in.
 *
 * The property this has to have is unusual enough to be worth stating: **the process that
 * wrote an entry must not be able to read it back.** Everything else here — ordering,
 * idempotency, what happens to bytes that will not decrypt — follows the rules the archive
 * already keeps, but that one is the reason this class exists rather than a plain file.
 */
class SpoolTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val pair = Spool.newKeyPair()
    private val alice = "+919900012345"

    private fun spool(dir: File = temp.root): Spool = Spool(dir)

    private fun incoming(body: String, at: Long) =
        PendingOp.Incoming(Channel.SMS, alice, body, at)

    // --- Sealing ------------------------------------------------------------------------

    @Test
    fun `an entry seals and opens again`() {
        val store = spool()
        val op = incoming("are we still on for tomorrow?", 1_756_000_000_000L)
        assertEquals(op, store.unseal(pair.private, store.seal(pair.public, op)))

        assertTrue(store.add(pair.public, op))
        val drained = mutableListOf<PendingOp>()
        val result = store.drain(pair.private) { drained.add(it); true }
        assertEquals(1, result.applied)
        assertEquals(listOf(op), drained)
    }

    @Test
    fun `every kind of queued change survives the round trip`() {
        // Each of these is a different thing that can happen with the app closed, and each
        // carries fields the replay cannot invent — an outgoing message's id most of all,
        // since its delivery reports are already addressed to it.
        val ops = listOf(
            PendingOp.Incoming(Channel.SMS, "VM-ALERTS", "483920 is your code", 100L, subscriptionId = 2),
            PendingOp.Outgoing("msg-id-1", Channel.SMS, "+919900012345", "on my way", 200L, MsgStatus.SENDING, 1),
            PendingOp.Status("msg-id-1", MsgStatus.DELIVERED, 300L),
            PendingOp.MarkRead(Channel.SMS, "+919900012345", 400L)
        )
        val store = spool()
        ops.forEach { assertTrue(store.add(pair.public, it)) }

        val drained = mutableListOf<PendingOp>()
        store.drain(pair.private) { drained.add(it); true }
        assertEquals(ops, drained)
    }

    @Test
    fun `the key that wrote an entry cannot read it`() {
        // The point of the whole design. A locked Echo holds only the public half, and the
        // ephemeral private key that produced the entry is gone before the write returns —
        // so this is what an attacker with the running phone has to work with.
        val store = spool()
        store.add(pair.public, incoming("private", 1L))

        val stranger = Spool.newKeyPair()
        var opened = 0
        val result = store.drain(stranger.private) { opened++; true }
        assertEquals("nothing may open with the wrong key", 0, opened)
        assertEquals(1, result.damaged)
        assertEquals("and the entry is still there", 1, store.size())
    }

    @Test
    fun `the message text is not in the file`() {
        val store = spool()
        store.add(pair.public, incoming("meet me at the north gate", 1L))
        val bytes = temp.root.listFiles()!!.single().readBytes()
        assertFalse(
            "the body is sitting in the spool file",
            String(bytes, Charsets.ISO_8859_1).contains("north gate")
        )
    }

    @Test
    fun `two entries with the same text seal differently`() {
        val store = spool()
        val op = incoming("same words", 1L)
        val first = store.seal(pair.public, op)
        val second = store.seal(pair.public, op)
        assertFalse("a fresh ephemeral key per entry", first.contentEquals(second))
        assertEquals(op, store.unseal(pair.private, first))
        assertEquals(op, store.unseal(pair.private, second))
    }

    @Test
    fun `a damaged entry is refused rather than half-read`() {
        val store = spool()
        val sealed = store.seal(pair.public, incoming("hello", 1L))
        assertNotNull(store.unseal(pair.private, sealed))

        assertNull("empty", store.unseal(pair.private, ByteArray(0)))
        assertNull("a future version", store.unseal(pair.private, sealed.copyOf().also { it[0] = 9 }))
        assertNull("truncated", store.unseal(pair.private, sealed.copyOf(sealed.size - 4)))
        val tampered = sealed.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1] + 1).toByte()
        assertNull("a flipped byte in the ciphertext", store.unseal(pair.private, tampered))
    }

    // --- The directory ------------------------------------------------------------------

    @Test
    fun `entries drain in the order they were queued, not the order of their timestamps`() {
        // A message sent from the shade and the report that follows it are two entries whose
        // order is their whole meaning, and they are written inside the same millisecond — so
        // ordering cannot come from the clock alone, and it must not come from the timestamps
        // inside the entries either. A carrier's idea of when a text was sent is routinely
        // minutes out and sometimes in the past; that is a fact about the text, not about when
        // Echo heard of it.
        val store = spool()
        val queued = listOf(
            PendingOp.Outgoing("msg-1", Channel.SMS, alice, "sent from the shade", 5_000L),
            PendingOp.Status("msg-1", MsgStatus.SENT, 5_000L),
            PendingOp.Status("msg-1", MsgStatus.DELIVERED, 5_000L),
            // An arrival whose carrier timestamp is older than everything above it.
            incoming("a text stamped yesterday", 1L)
        )
        queued.forEach { store.add(pair.public, it) }

        val drained = mutableListOf<PendingOp>()
        store.drain(pair.private) { drained.add(it); true }
        assertEquals(queued, drained)
    }

    @Test
    fun `a long queue keeps its order across the digit boundary`() {
        // Zero-padded names, so a string sort is a numeric sort — the sequence going from 9 to
        // 10 must not put the tenth entry second.
        val store = spool()
        val bodies = (1..25).map { "text $it" }
        bodies.forEach { store.add(pair.public, incoming(it, 1_000L)) }

        val drained = mutableListOf<String>()
        store.drain(pair.private) { drained.add((it as PendingOp.Incoming).body); true }
        assertEquals(bodies, drained)
    }

    @Test
    fun `a drained entry is deleted and a replay of the same drain finds nothing`() {
        val store = spool()
        repeat(3) { store.add(pair.public, incoming("text $it", it.toLong() + 1)) }
        assertEquals(3, store.size())

        assertEquals(3, store.drain(pair.private) { true }.applied)
        assertEquals(0, store.size())
        assertEquals(0, store.drain(pair.private) { true }.applied)
    }

    @Test
    fun `an entry the store could not accept is left for the next unlock`() {
        // The replay writes to the archive, and a write can fail. Deleting the queued copy of
        // a message that never landed anywhere would lose it for good, so it stays.
        val store = spool()
        store.add(pair.public, incoming("keep me", 1L))
        store.add(pair.public, incoming("and me", 2L))

        val result = store.drain(pair.private) { error("the archive would not take it") }
        assertEquals(0, result.applied)
        assertEquals("both still queued", 2, store.size())

        // And a store that simply says no — a full disk, where the write is swallowed rather
        // than thrown — must be treated the same way. Until the archive has it, this file is
        // the only copy of that message.
        assertEquals(0, store.drain(pair.private) { false }.applied)
        assertEquals("still queued", 2, store.size())

        assertEquals("and they arrive on the next attempt", 2, store.drain(pair.private) { true }.applied)
    }

    @Test
    fun `a half-written entry is swept and never replayed`() {
        // The counterpart of RecordStore's rule: a .tmp file is by definition incomplete, and
        // nothing acknowledged the entry it would have become.
        val store = spool()
        store.add(pair.public, incoming("real", 1L))
        File(temp.root, "0000000000002-abcdef12.spl.tmp").writeBytes(ByteArray(40) { 0x41 })

        val drained = mutableListOf<PendingOp>()
        store.drain(pair.private) { drained.add(it); true }
        assertEquals(1, drained.size)
        assertEquals(0, temp.root.listFiles()!!.size)
    }

    @Test
    fun `an unreadable entry is skipped and left on disk, never deleted`() {
        // The same rule the archive keeps. Bytes that cannot be read might still be someone's
        // message, and a later build may do better with them than this one can.
        val store = spool()
        store.add(pair.public, incoming("readable", 2L))
        File(temp.root, "0000000000001-deadbeef.spl").writeBytes(ByteArray(64) { 0x42 })

        val result = store.drain(pair.private) { true }
        assertEquals(1, result.applied)
        assertEquals(1, result.damaged)
        assertEquals("the damaged one is still there", 1, temp.root.listFiles()!!.size)
    }

    @Test
    fun `a spool that has never been written to is simply empty`() {
        val store = spool(File(temp.root, "not-created-yet"))
        assertEquals(0, store.size())
        assertEquals(Spool.Drained(0, 0), store.drain(pair.private) { true })
    }

    @Test
    fun `clear empties it`() {
        val store = spool()
        repeat(4) { store.add(pair.public, incoming("text $it", it.toLong() + 1)) }
        store.clear()
        assertEquals(0, store.size())
    }
}
