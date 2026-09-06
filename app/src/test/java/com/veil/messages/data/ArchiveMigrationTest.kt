package com.veil.messages.data

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The move from one encrypted blob to one record per conversation, which rewrites the whole
 * of a real user's archive the first time the new build starts. `MessageStoreMergeTest`
 * exists for the same reason and these are its sibling: the migration cannot be tried out
 * first on the phone it matters on, so it is proved here instead.
 *
 * The rule the tests are really about is the one in [MessageStore.load]: **the single copy of
 * someone's history is never deleted until a second, readable copy has been proved to exist.**
 */
class ArchiveMigrationTest {

    @get:Rule val temp = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun records(dir: File = temp.newFolder()) =
        RecordStore(dir, RecordStore.keyOf(ByteArray(32) { 3 }), ByteArray(16) { 9 })

    private fun msg(convoId: String, body: String, timestamp: Long, incoming: Boolean = true) =
        Message(
            id = "$convoId/$timestamp", conversationId = convoId, body = body,
            timestamp = timestamp, incoming = incoming, channel = Channel.SMS
        )

    private fun convo(title: String, count: Int, from: Long = 1_000L): Conversation {
        val id = MessageStore.conversationId(Channel.SMS, title)
        return Conversation(
            id, title, Channel.SMS,
            (0 until count).map { msg(id, "message $it to $title", from + it, it % 2 == 0) }.toMutableList()
        )
    }

    /** The archive as it sat under `conversations_v1` before this session. */
    private fun blobOf(vararg conversations: Conversation): String =
        json.encodeToString(ListSerializer(Conversation.serializer()), conversations.toList())

    // --- The migration itself ----------------------------------------------------------

    @Test
    fun `a v1 blob becomes one record per conversation, losing nothing`() {
        val store = records()
        val blob = blobOf(convo("+919900012345", 4), convo("VM-ALERTS", 2), convo("+919900067890", 3))

        val migration = MessageStore.migrate(blob, store)

        assertTrue(migration.recordsAuthoritative)
        assertTrue("the old blob may only be dropped once the copy is proved", migration.legacyCanBeDropped)
        assertEquals(3, store.readAll().records.size)
        assertEquals(9, migration.conversations.sumOf { it.messages.size })
        assertEquals(
            migration.conversations.map { it.id }.toSet(),
            MessageStore.readAll(store).map { it.id }.toSet()
        )
    }

    @Test
    fun `a store with a single thread migrates`() {
        val store = records()
        val migration = MessageStore.migrate(blobOf(convo("+919900012345", 1)), store)
        assertTrue(migration.legacyCanBeDropped)
        assertEquals(1, MessageStore.readAll(store).size)
        assertEquals("message 0 to +919900012345", MessageStore.readAll(store).single().messages.single().body)
    }

    @Test
    fun `an empty store migrates to an empty archive`() {
        val store = records()
        val migration = MessageStore.migrate("[]", store)
        assertTrue(migration.legacyCanBeDropped)
        assertEquals(0, MessageStore.readAll(store).size)
    }

    @Test
    fun `every message survives with its body, timestamp, direction and read flag`() {
        val store = records()
        val before = convo("+919900012345", 6).copy(
            messages = mutableListOf(
                msg("SMS:9900012345", "unread one", 10L).copy(read = false),
                msg("SMS:9900012345", "sent one", 20L, incoming = false).copy(status = MsgStatus.DELIVERED),
                msg("SMS:9900012345", "failed one", 30L, incoming = false).copy(status = MsgStatus.FAILED)
            )
        )
        MessageStore.migrate(blobOf(before), store)

        val after = MessageStore.readAll(store).single()
        assertEquals(before.messages.map { it.body }, after.messages.map { it.body })
        assertEquals(before.messages.map { it.timestamp }, after.messages.map { it.timestamp })
        assertEquals(before.messages.map { it.incoming }, after.messages.map { it.incoming })
        assertEquals(before.messages.map { it.status }, after.messages.map { it.status })
        assertEquals(1, after.unreadCount)
    }

    /** The v1 blob is the shape that needed the thread-key repair, so it runs on the way past. */
    @Test
    fun `threads split across two spellings of a number are folded on the way through`() {
        val store = records()
        val a = Conversation("9900012345", "9900012345", Channel.SMS,
            mutableListOf(msg("9900012345", "from the address book", 100L)))
        val b = Conversation("+919900012345", "+919900012345", Channel.SMS,
            mutableListOf(msg("+919900012345", "from the carrier", 200L)))

        MessageStore.migrate(blobOf(a, b), store)

        val merged = MessageStore.readAll(store).single()
        assertEquals(2, merged.messages.size)
        assertEquals("+919900012345", merged.title)
        assertEquals(MessageStore.conversationId(Channel.SMS, "9900012345"), merged.id)
    }

    // --- The second launch -------------------------------------------------------------

    @Test
    fun `the second launch reads the same archive back`() {
        val store = records()
        val blob = blobOf(convo("+919900012345", 4), convo("VM-ALERTS", 2))
        val first = MessageStore.migrate(blob, store)

        // Second launch: the marker is set, so load() only reads the records.
        val second = MessageStore.readAll(store)

        assertEquals(first.conversations.map { it.id }, second.map { it.id })
        assertEquals(
            first.conversations.map { c -> c.messages.map { it.body } },
            second.map { c -> c.messages.map { it.body } }
        )
    }

    @Test
    fun `running the migration twice changes nothing`() {
        val dir = temp.newFolder()
        val blob = blobOf(convo("+919900012345", 4), convo("VM-ALERTS", 2))
        MessageStore.migrate(blob, records(dir))
        val afterFirst = dir.listFiles()!!.map { it.name }.sorted()

        val again = MessageStore.migrate(blob, records(dir))

        assertTrue(again.legacyCanBeDropped)
        assertEquals(afterFirst, dir.listFiles()!!.map { it.name }.sorted())
        assertEquals(6, MessageStore.readAll(records(dir)).sumOf { it.messages.size })
    }

    @Test
    fun `a half-written attempt is discarded rather than added to`() {
        val dir = temp.newFolder()
        val store = records(dir)
        store.write("SMS:9900000000", "not a conversation".toByteArray())

        MessageStore.migrate(blobOf(convo("+919900012345", 2)), store)

        assertEquals("the leftover record should be gone, not kept", 1, store.readAll().records.size)
        assertEquals(1, MessageStore.readAll(store).size)
    }

    // --- Weight ------------------------------------------------------------------------

    @Test
    fun `an archive of five thousand messages migrates intact`() {
        val store = records()
        val threads = (0 until 50).map { convo("+91990000${1000 + it}", 100) }
        val blob = blobOf(*threads.toTypedArray())

        val migration = MessageStore.migrate(blob, store)

        assertTrue(migration.legacyCanBeDropped)
        val back = MessageStore.readAll(store)
        assertEquals(50, back.size)
        assertEquals(5_000, back.sumOf { it.messages.size })
        assertEquals(threads.map { it.id }.toSet(), back.map { it.id }.toSet())
        assertEquals(
            threads.first().messages.map { it.body }.toSet(),
            back.first { it.id == threads.first().id }.messages.map { it.body }.toSet()
        )
    }

    /**
     * The cost the session exists to remove, stated in bytes rather than with a stopwatch.
     * Before this, recording one arriving text re-encrypted every message on the phone.
     */
    @Test
    fun `recording a message rewrites its thread and not the archive`() {
        val dir = temp.newFolder()
        val store = records(dir)
        val threads = (0 until 50).map { convo("+91990000${1000 + it}", 100) }
        MessageStore.migrate(blobOf(*threads.toTypedArray()), store)
        val before = dir.listFiles()!!.associate { it.name to it.readBytes() }
        val archive = before.values.sumOf { it.size }

        // One text arrives in one thread.
        val thread = threads.first()
        val grown = thread.copy(messages = (thread.messages + msg(thread.id, "new", 9_999L)).toMutableList())
        store.write(grown.id, json.encodeToString(Conversation.serializer(), grown).toByteArray())

        val after = dir.listFiles()!!.associate { it.name to it.readBytes() }
        val changed = after.filterNot { before[it.key].contentEquals(it.value) }
        assertEquals("one thread changed, so one file should have", 1, changed.size)
        assertTrue(
            "a write cost ${changed.values.single().size} bytes of a $archive-byte archive",
            changed.values.single().size * 20 < archive
        )
    }

    // --- When it cannot be done --------------------------------------------------------

    /**
     * A full disk is the realistic way for this to happen. What must not happen is Echo
     * deciding the copy worked and deleting the only one that exists.
     */
    @Test
    fun `a migration that cannot write keeps the old blob and stays on it`() {
        val blocked = File(temp.newFolder(), "archive").also { it.writeText("this is a file, not a directory") }
        val store = records(blocked)

        val migration = MessageStore.migrate(blobOf(convo("+919900012345", 3)), store)

        assertFalse("records must not become authoritative", migration.recordsAuthoritative)
        assertFalse("the old blob must survive", migration.legacyCanBeDropped)
        assertEquals("and the messages are still in memory", 3, migration.conversations.sumOf { it.messages.size })
    }

    /**
     * An old blob that will not parse has nothing to give, but that is not a reason to throw
     * it away: it is still the bytes of someone's history, and a later build might read them.
     */
    @Test
    fun `an unreadable blob is left where it is`() {
        val store = records()
        val migration = MessageStore.migrate("{not json", store)

        assertTrue("there is nothing to carry, so records take over", migration.recordsAuthoritative)
        assertFalse("but the bytes are not deleted", migration.legacyCanBeDropped)
        assertEquals(0, migration.conversations.size)
    }

    @Test
    fun `a record that will not decrypt costs its thread and no others`() {
        val dir = temp.newFolder()
        val store = records(dir)
        MessageStore.migrate(blobOf(convo("+919900012345", 3), convo("VM-ALERTS", 2)), store)

        val victim = dir.listFiles()!!.first()
        victim.writeBytes(victim.readBytes().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })

        val back = MessageStore.readAll(store)
        assertEquals(1, back.size)
        assertTrue("the unreadable record is left on disk", victim.exists())
    }

    // --- Which threads a change writes -------------------------------------------------

    @Test
    fun `an import reports only the threads it changed`() {
        val existing = listOf(convo("+919900012345", 2), convo("VM-ALERTS", 2), convo("+919900067890", 2))
        val result = MessageStore.mergeImports(
            existing,
            listOf(ImportItem(Channel.SMS, "VM-ALERTS", "483920 is your code", 9_000L, true))
        )
        assertEquals(1, result.added)
        assertEquals(setOf(MessageStore.conversationId(Channel.SMS, "VM-ALERTS")), result.touched)
    }

    @Test
    fun `an import of nothing new touches nothing`() {
        val existing = listOf(convo("+919900012345", 2))
        val already = existing.single().messages.first()
        val result = MessageStore.mergeImports(
            existing,
            listOf(ImportItem(Channel.SMS, "+919900012345", already.body, already.timestamp, already.incoming))
        )
        assertEquals(0, result.added)
        assertTrue(result.touched.isEmpty())
    }

    /** Upgrading a thread's address to the fuller spelling changes the record too. */
    @Test
    fun `a thread whose address improves is written even when the message is a duplicate`() {
        val bare = convo("9900012345", 1)
        val already = bare.messages.single()
        val result = MessageStore.mergeImports(
            listOf(bare),
            listOf(ImportItem(Channel.SMS, "+919900012345", already.body, already.timestamp, already.incoming))
        )
        assertEquals(0, result.added)
        assertEquals(setOf(bare.id), result.touched)
        assertEquals("+919900012345", result.conversations.single().title)
    }
}
