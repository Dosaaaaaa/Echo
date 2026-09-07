package com.veil.messages.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The archive moved out of one encrypted preferences value and into a directory of one
 * encrypted file per conversation, so that a text arriving stops rewriting every message on
 * the phone. These pin what a record file promises: that it round-trips bytes, that writing
 * one leaves the others alone, and that a file which has been altered, moved or written under
 * a different key is refused rather than half-believed.
 */
class RecordStoreTest {

    @get:Rule val temp = TemporaryFolder()

    private val salt = ByteArray(16) { it.toByte() }

    private fun store(dir: File = temp.newFolder(), key: ByteArray = ByteArray(32) { 7 }) =
        RecordStore(dir, RecordStore.keyOf(key), salt)

    private fun bytes(s: String) = s.toByteArray(Charsets.UTF_8)

    @Test
    fun `a record round-trips`() {
        val store = store()
        store.write("SMS:9900012345", bytes("""{"id":"SMS:9900012345"}"""))
        assertEquals("""{"id":"SMS:9900012345"}""", store.read("SMS:9900012345")!!.toString(Charsets.UTF_8))
    }

    @Test
    fun `an empty value is a record, not a missing one`() {
        val store = store()
        store.write("empty", ByteArray(0))
        assertArrayEquals(ByteArray(0), store.read("empty"))
    }

    @Test
    fun `nothing is stored under an id never written`() {
        assertNull(store().read("SMS:9900012345"))
    }

    /** S14 stores the parts of a picture message here. A text-only store would need base64. */
    @Test
    fun `values may be arbitrary binary`() {
        val store = store()
        val jpegish = ByteArray(256) { it.toByte() }
        store.write("part", jpegish)
        assertArrayEquals(jpegish, store.read("part"))
    }

    /** The whole point of the session: a write costs one thread, not the archive. */
    @Test
    fun `writing one record leaves the others byte-identical`() {
        val dir = temp.newFolder()
        val store = store(dir)
        store.write("a", bytes("first"))
        val a = dir.listFiles()!!.single()
        store.write("b", bytes("second"))
        val b = dir.listFiles()!!.first { it.name != a.name }
        val aBefore = a.readBytes()
        val bBefore = b.readBytes()

        store.write("a", bytes("first, again"))

        assertArrayEquals("an untouched thread's file was rewritten", bBefore, b.readBytes())
        assertFalse("the changed thread's file was not rewritten", aBefore.contentEquals(a.readBytes()))
        assertEquals("second", store.read("b")!!.toString(Charsets.UTF_8))
    }

    @Test
    fun `a record can be replaced and deleted`() {
        val store = store()
        store.write("a", bytes("one"))
        store.write("a", bytes("two"))
        assertEquals("two", store.read("a")!!.toString(Charsets.UTF_8))
        assertTrue(store.delete("a"))
        assertNull(store.read("a"))
        assertFalse("deleting nothing reports nothing", store.delete("a"))
    }

    @Test
    fun `readAll hands back every record by id`() {
        val store = store()
        store.write("SMS:1", bytes("one"))
        store.write("SMS:2", bytes("two"))
        val snapshot = store.readAll()
        assertEquals(setOf("SMS:1", "SMS:2"), snapshot.records.keys)
        assertEquals("two", snapshot.records["SMS:2"]!!.toString(Charsets.UTF_8))
        assertEquals(0, snapshot.damaged)
    }

    @Test
    fun `readAll on a directory that does not exist yet is empty, not a crash`() {
        val store = store(File(temp.newFolder(), "not-created"))
        assertEquals(0, store.readAll().records.size)
    }

    @Test
    fun `clear empties the directory`() {
        val dir = temp.newFolder()
        val store = store(dir)
        store.write("a", bytes("one"))
        store.write("b", bytes("two"))
        store.clear()
        assertEquals(0, store.readAll().records.size)
        assertEquals(0, dir.listFiles()!!.size)
    }

    /** An id is a phone number. A directory listing must not be an address book. */
    @Test
    fun `the file name gives nothing away about the id`() {
        val dir = temp.newFolder()
        store(dir).write("SMS:9900012345", bytes("hello"))
        val name = dir.listFiles()!!.single().name
        assertFalse(name.contains("9900012345"))
        assertFalse(name.contains("SMS"))
        assertTrue(name.matches(Regex("[0-9a-f]{64}\\.rec")))
    }

    @Test
    fun `a different install salts its names differently`() {
        val a = temp.newFolder()
        val b = temp.newFolder()
        RecordStore(a, RecordStore.keyOf(ByteArray(32) { 7 }), ByteArray(16) { 1 })
            .write("SMS:9900012345", bytes("x"))
        RecordStore(b, RecordStore.keyOf(ByteArray(32) { 7 }), ByteArray(16) { 2 })
            .write("SMS:9900012345", bytes("x"))
        assertNotEquals(a.listFiles()!!.single().name, b.listFiles()!!.single().name)
    }

    @Test
    fun `ids that are not file names are still one record each`() {
        val dir = temp.newFolder()
        val store = store(dir)
        val awkward = listOf("..", "/", "SMS:+91 99000 12345", "SMS:नमस्ते", "a".repeat(500))
        awkward.forEachIndexed { i, id -> store.write(id, bytes("value $i")) }
        assertEquals(awkward.size, dir.listFiles()!!.size)
        awkward.forEachIndexed { i, id ->
            assertEquals("value $i", store.read(id)!!.toString(Charsets.UTF_8))
        }
    }

    @Test
    fun `an altered record is refused rather than half-read`() {
        val dir = temp.newFolder()
        val store = store(dir)
        store.write("a", bytes("the original message"))
        val file = dir.listFiles()!!.single()
        val raw = file.readBytes()
        raw[raw.size - 3] = (raw[raw.size - 3] + 1).toByte()
        file.writeBytes(raw)

        assertNull(store.read("a"))
        val snapshot = store.readAll()
        assertEquals(0, snapshot.records.size)
        assertEquals(1, snapshot.damaged)
        assertTrue("damaged records are never deleted", file.exists())
    }

    @Test
    fun `a record written under another key is not readable`() {
        val dir = temp.newFolder()
        store(dir, key = ByteArray(32) { 1 }).write("a", bytes("secret"))
        val other = store(dir, key = ByteArray(32) { 2 })
        assertNull(other.read("a"))
        assertEquals(1, other.readAll().damaged)
    }

    /** A record carries its own id, so a file copied into another record's slot is caught. */
    @Test
    fun `a record moved into another record's slot is refused`() {
        val dir = temp.newFolder()
        val store = store(dir)
        store.write("SMS:1", bytes("mine"))
        val mine = dir.listFiles()!!.single()
        store.write("SMS:2", bytes("theirs"))
        val theirs = dir.listFiles()!!.first { it.name != mine.name }

        theirs.writeBytes(mine.readBytes())

        assertNull("the moved record must not answer for its new slot", store.read("SMS:2"))
        val snapshot = store.readAll()
        assertEquals(setOf("SMS:1"), snapshot.records.keys)
        assertEquals(1, snapshot.damaged)
    }

    /** A write interrupted by a crash leaves a .tmp behind; it is incomplete by definition. */
    @Test
    fun `a leftover temporary file is swept and never counted`() {
        val dir = temp.newFolder()
        val store = store(dir)
        store.write("a", bytes("one"))
        val stale = File(dir, "deadbeef.tmp").also { it.writeBytes(bytes("half a record")) }

        val snapshot = store.readAll()
        assertEquals(setOf("a"), snapshot.records.keys)
        assertEquals(0, snapshot.damaged)
        assertFalse(stale.exists())
    }

    // --- With the archive locked ------------------------------------------------------

    /**
     * Since S07 the key is unwrapped from the passcode and is simply absent while Echo is
     * locked. A locked store must not improvise: reading nothing is correct, and writing has
     * to fail loudly enough that the caller queues the message somewhere else instead of
     * believing it was stored.
     */
    @Test
    fun `a locked store reads as empty and refuses to write`() {
        val dir = temp.newFolder()
        val open = store(dir)
        open.write("SMS:1", bytes("a real message"))

        val locked = RecordStore(dir) { null }
        assertFalse(locked.isOpen)
        assertNull("no key, no record", locked.read("SMS:1"))
        assertEquals(emptyMap<String, ByteArray>(), locked.readAll().records)
        assertEquals("and nothing is called damaged", 0, locked.readAll().damaged)

        assertThrows(RecordStore.Locked::class.java) { locked.write("SMS:2", bytes("lost")) }
        assertThrows(RecordStore.Locked::class.java) { locked.delete("SMS:1") }
    }

    @Test
    fun `locking never touches what is on disk`() {
        // The records are the archive. A locked store that swept, truncated or rewrote
        // anything would be destroying messages every time the screen went off.
        val dir = temp.newFolder()
        val open = store(dir)
        open.write("SMS:1", bytes("keep me"))
        val before = dir.listFiles()!!.associate { it.name to it.readBytes().toList() }

        val locked = RecordStore(dir) { null }
        locked.readAll()
        runCatching { locked.write("SMS:2", bytes("nope")) }
        runCatching { locked.delete("SMS:1") }

        assertEquals(before, dir.listFiles()!!.associate { it.name to it.readBytes().toList() })
        assertEquals("and it all comes back on unlock", "keep me", open.read("SMS:1")!!.toString(Charsets.UTF_8))
    }

    @Test
    fun `the same records open again once the keys come back`() {
        // A store whose keys arrive late has to be the same store, not a new one — this is
        // what an unlock actually is.
        val dir = temp.newFolder()
        store(dir).write("SMS:1", bytes("written before the lock"))

        var keys: ArchiveKey.Keys? = null
        val reopening = RecordStore(dir) { keys }
        assertEquals(0, reopening.readAll().records.size)

        keys = ArchiveKey.Keys(RecordStore.keyOf(ByteArray(32) { 7 }), salt)
        assertEquals("written before the lock", reopening.read("SMS:1")!!.toString(Charsets.UTF_8))
    }
}
