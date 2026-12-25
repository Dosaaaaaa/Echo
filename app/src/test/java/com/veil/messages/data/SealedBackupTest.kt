package com.veil.messages.data

import com.veil.messages.ui.Every
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The backup made with nobody there. It may one day be the only copy of a history, and it is made
 * from files nothing in the process can read, so what these prove is that everything in the archive
 * comes back out of it, and that whatever is damaged costs only itself.
 */
class SealedBackupTest {

    @get:Rule val tmp = TemporaryFolder()

    private val passphrase = "correct horse battery"
    private val keys = ArchiveKey.Keys(RecordStore.newKey(), RecordStore.newNameSalt())
    private val spoolKeys = Spool.newKeyPair()
    private val settingsKey = SealedBackup.newSettingsKey()
    private val wrapped = SealedBackup.wrap(passphrase, keys, spoolKeys.private, settingsKey, iterations = 1_000)
    private val settings = BackupPayload(
        exportedAt = 5, appVersion = "t", contacts = listOf(Contact("c", "Asha", "+919900012345")),
        pinned = listOf("9900012345"), drafts = mapOf("SMS:9900012345" to "half")
    )
    private lateinit var records: RecordStore
    private lateinit var spool: Spool

    @Before fun open() {
        records = RecordStore(tmp.newFolder("archive"), keys.data, keys.nameSalt)
        spool = Spool(tmp.newFolder("spool"))
    }

    private fun thread(n: Int, vararg bodies: String): Conversation {
        val address = "+9199000%05d".format(n)
        val id = MessageStore.conversationId(Channel.SMS, address)
        return Conversation(id, address, Channel.SMS, bodies.mapIndexed { i, body ->
            Message("m$n-$i", id, body, 1_000L * (i + 1), incoming = i % 2 == 0, channel = Channel.SMS,
                status = if (i % 2 == 0) MsgStatus.NONE else MsgStatus.SENT, starred = i == 0)
        }.toMutableList())
    }

    private fun store(vararg threads: Conversation) = threads.forEach {
        records.write(it.id, Json.encodeToString(Conversation.serializer(), it).toByteArray())
    }

    private fun files() = SealedBackup.Files(records.rawFiles(), spool.rawFiles())
    private fun build() = SealedBackup.build(wrapped, settingsKey, files(), settings, every = 3_600_000)
    private fun read(bytes: ByteArray) = Backup.decode(bytes, passphrase)

    @Test fun `everything comes back`() {
        val threads = (1..40).map { thread(it, "one $it", "two $it", "three") }
        store(*threads.toTypedArray())
        val back = read(build())
        assertEquals(threads.toSet(), back.conversations.toSet())
        assertEquals(settings.contacts, back.contacts)
        assertEquals(settings.pinned, back.pinned)
        assertEquals(settings.drafts, back.drafts)
        assertEquals(0, back.unreadable)
        assertEquals(3_600_000, back.automaticEvery)
    }

    @Test fun `copying the archive needs no key`() {
        store(thread(1, "hello"))
        val locked = RecordStore(File(tmp.root, "archive")) { null }
        assertEquals(records.rawFiles().keys, locked.rawFiles().keys)
        val bytes = SealedBackup.build(wrapped, settingsKey, SealedBackup.Files(locked.rawFiles(), emptyMap()), settings, 1)
        assertEquals("hello", read(bytes).conversations.single().messages.single().body)
    }

    @Test fun `nothing readable is in the file`() {
        store(thread(12345, "meet me at nine"))
        val text = String(build(), Charsets.ISO_8859_1)
        for (secret in listOf("meet me", "9900012345", "Asha", "half", passphrase)) assertFalse(secret, secret in text)
    }

    @Test fun `the wrong passphrase opens nothing`() {
        store(thread(1, "hello"))
        try { Backup.decode(build(), "correct horse batterz"); fail() } catch (_: BackupError.WrongPassphrase) {}
        try { SealedBackup.wrap("short", keys, null, settingsKey); fail() } catch (_: BackupError.PassphraseTooShort) {}
    }

    @Test fun `it is recognised without the passphrase, and other files are not`() {
        assertEquals(Backup.Header(1, true), Backup.peek(build()))
        assertNull(Backup.peek("PK\u0003\u0004 but not one of ours".toByteArray()))
        try { Backup.decode("PK\u0003\u0004 nor this".toByteArray(), passphrase); fail() } catch (_: BackupError.NotABackup) {}
        val exported = Backup.encode(settings, passphrase)
        assertEquals(settings.contacts, Backup.decode(exported, passphrase).contacts)
        assertEquals("an export was made by hand", 0, Backup.decode(exported, passphrase).automaticEvery)
    }

    @Test fun `a damaged thread costs that thread`() {
        store(thread(1, "a"), thread(2, "b"), thread(3, "c"))
        val raw = records.rawFiles().toMutableMap()
        val victim = raw.keys.first()
        raw[victim] = raw.getValue(victim).copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        val back = read(SealedBackup.build(wrapped, settingsKey, SealedBackup.Files(raw, emptyMap()), settings, 1))
        assertEquals(2, back.conversations.size)
        assertEquals(1, back.unreadable)
    }

    @Test fun `a record under another record's name is refused`() {
        store(thread(1, "a"), thread(2, "b"))
        val (x, y) = records.rawFiles().entries.toList()
        val swapped = mapOf(x.key to y.value, y.key to y.value)
        val back = read(SealedBackup.build(wrapped, settingsKey, SealedBackup.Files(swapped, emptyMap()), settings, 1))
        assertEquals(1, back.conversations.size)
        assertEquals(1, back.unreadable)
    }

    @Test fun `a file cut short gives up what came before the cut, and says so`() {
        store(*(1..20).map { thread(it, "message $it") }.toTypedArray())
        val whole = build()
        val back = read(whole.copyOf(whole.size * 2 / 3))
        assertTrue(back.conversations.size in 1..19)
        assertEquals("every missing thread is counted", 20 - back.conversations.size, back.unreadable)
        assertEquals("the settings come first in the file", settings.contacts, back.contacts)
    }

    @Test fun `what arrived while locked is in it, filed`() {
        store(thread(1, "hello"))
        val address = "+919900000001"
        fun add(op: PendingOp) = assertTrue(spool.add(spoolKeys.public, op))
        add(PendingOp.Incoming(Channel.SMS, address, "are you there", 9_000))
        add(PendingOp.MarkRead(Channel.SMS, address, 9_500))
        add(PendingOp.Outgoing("o1", Channel.SMS, address, "yes", 10_000))
        add(PendingOp.Status("o1", MsgStatus.SENT, 10_100))
        add(PendingOp.Status("o1", MsgStatus.DELIVERED, 10_200))
        add(PendingOp.Incoming(Channel.SMS, address, "good", 11_000))
        add(PendingOp.Incoming(Channel.SMS, "+919900000002", "someone new", 12_000))

        val back = read(build())
        assertEquals(0, back.unreadable)
        val first = back.conversations.single { it.messages.size > 1 }
        assertEquals(listOf("hello", "are you there", "yes", "good"), first.messages.map { it.body })
        assertEquals(MsgStatus.DELIVERED, first.messages[2].status)
        assertEquals("only what came after it was marked read", 1, first.unreadCount)
        assertEquals("someone new", back.conversations.single { it.id != first.id }.messages.single().body)
    }

    @Test fun `a text that was filed while the backup was being made is there once`() {
        store(thread(1, "hello"))
        spool.add(spoolKeys.public, PendingOp.Incoming(Channel.SMS, "+919900000001", "hello", 1_000))
        assertEquals(1, read(build()).messageCount)
    }

    @Test fun `a report on a message already filed reaches it`() {
        store(thread(1, "hi", "on my way"))
        spool.add(spoolKeys.public, PendingOp.Status("m1-1", MsgStatus.DELIVERED, 7_000))
        val sent = read(build()).conversations.single().messages[1]
        assertEquals(MsgStatus.DELIVERED, sent.status)
        assertEquals(7_000, sent.deliveredAt)
    }

    @Test fun `nothing new is not written again, and anything new is`() {
        store(thread(1, "hello"))
        val before = AutoBackup.digestOf(files(), settings, 1)
        assertEquals("the date is not news", before, AutoBackup.digestOf(files(), settings.copy(exportedAt = 99), 1))
        assertNotEquals(before, AutoBackup.digestOf(files(), settings.copy(pinned = emptyList()), 1))
        assertNotEquals(before, AutoBackup.digestOf(files(), settings, 2))
        store(thread(1, "hello", "again"))
        assertNotEquals(before, AutoBackup.digestOf(files(), settings, 1))
    }

    @Test fun `an archive that suddenly has nothing in it never replaces one that did`() {
        assertFalse(AutoBackup.mayReplace(threadsBefore = 12, threadsNow = 0))
        assertTrue(AutoBackup.mayReplace(threadsBefore = 12, threadsNow = 1))
        assertTrue("a new Echo has nothing yet", AutoBackup.mayReplace(threadsBefore = 0, threadsNow = 0))
    }

    @Test fun `any schedule from thirty minutes to seven days, and none outside it`() {
        assertEquals(12 * 3_600_000L, AutoBackup.DEFAULT_EVERY)
        assertNull(Every.parse("29", Every.MINUTES))
        assertEquals(AutoBackup.SHORTEST, Every.parse("30", Every.MINUTES))
        assertEquals(95 * 60_000L, Every.parse("95", Every.MINUTES))
        assertEquals(AutoBackup.LONGEST, Every.parse("7", Every.DAYS))
        assertEquals(AutoBackup.LONGEST, Every.parse("168", Every.HOURS))
        for (bad in listOf("8", "0", "", "99999999999999999999")) assertNull(bad, Every.parse(bad, Every.DAYS))
        assertEquals(Every.MINUTES, Every.of(95 * 60_000L))
        assertEquals(Every.HOURS, Every.of(AutoBackup.DEFAULT_EVERY))
        assertEquals(Every.DAYS, Every.of(48 * 3_600_000L))
    }

    @Test fun `due when its time has passed, or the clock went back`() {
        val state = AutoBackupState(on = true, every = 100, checkedAt = 1_000)
        assertFalse(state.isDue(1_099))
        assertTrue(state.isDue(1_100))
        assertTrue(state.isDue(500))
        assertFalse(state.copy(on = false).isDue(9_999))
    }
}
