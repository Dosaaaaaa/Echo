package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A reinstalled Echo finds the same history in two places: the backup, and the texts the phone kept
 * for itself. The phone's copies agree on the words and on little else. They have no stars, are in
 * no archive, and go by the phone's clock.
 *
 * The backup goes in first when it is restored from the question Echo opens with, and second when
 * someone starts fresh and restores it from Settings a week later. Neither way round may lose a
 * text, a star or an archived chat, or bring anything in twice.
 */
class RestoreAfterReinstallTest {

    private val anaya = "+919900012345"
    private val bank = "VM-ALERTS"
    private val noon = 1_766_730_600_000L
    private val second = 1_000L
    private val minute = 60 * second
    private val day = 24 * 60 * minute

    private fun idOf(address: String) = MessageStore.conversationId(Channel.SMS, address)

    private fun kept(
        address: String, body: String, at: Long, incoming: Boolean = false, starred: Boolean = false
    ) = Message("$body-$at", idOf(address), body, at, incoming, Channel.SMS, starred = starred)

    private fun thread(address: String, vararg messages: Message) =
        Conversation(idOf(address), address, Channel.SMS, messages.toMutableList())

    private fun onPhone(
        address: String, body: String, at: Long, incoming: Boolean = false, sentAt: Long = 0
    ) = ImportItem(Channel.SMS, address, body, at, incoming, sentAt = sentAt)

    private val backup = BackupPayload(
        exportedAt = noon + day, appVersion = "1.20-echo",
        conversations = listOf(
            thread(
                anaya,
                kept(anaya, "home?", noon, incoming = true, starred = true),
                kept(anaya, "ok", noon + minute),
                kept(anaya, "ok", noon + 2 * minute, starred = true),
                kept(anaya, "only ever in Echo", noon + 3 * minute, starred = true)
            ),
            thread(bank, kept(bank, "Your bill is due", noon, incoming = true))
        ),
        archived = listOf(idOf(bank))
    )

    /** What the phone has of it, newest first as it lists them, and a text from before Echo. */
    private val phone = listOf(
        onPhone(anaya, "ok", noon + 2 * minute + 3 * second),
        onPhone(anaya, "ok", noon + minute + 2 * second),
        onPhone(bank, "Your bill is due", noon + 5 * second, incoming = true, sentAt = noon),
        onPhone(anaya, "home?", noon + 4 * second, incoming = true, sentAt = noon),
        onPhone(anaya, "from before Echo", noon - 300 * day, incoming = true, sentAt = noon - 300 * day)
    )

    private var bankIsMuted = false
    private fun mayAnnounce(address: String) = !(bankIsMuted && address == bank)

    private class After(val threads: List<Conversation>, val archived: Set<String>) {
        /** Each text with its star. Not its time, which is that of whichever copy came first. */
        val texts = threads.flatMap { t -> t.messages.map { "${t.id} ${it.incoming} ${it.body} ${it.starred}" } }.sorted()
    }

    private fun restored(here: List<Conversation>): After {
        val items = MessageStore.datedAsHere(here, Restore.toImportItems(backup.conversations))
        val threads = MessageStore.mergeImports(here, items).conversations
        return After(threads, Restore.archivesToAdd(threads, items, backup.archived, ::mayAnnounce).toSet())
    }

    private fun imported(here: After, phone: List<ImportItem>): After {
        val new = MessageStore.newToEcho(here.threads, phone)
        val back = MessageStore.laterThanHere(here.threads, new)
            .filter { !it.incoming || mayAnnounce(it.address) }.map { idOf(it.address) }
        return After(MessageStore.mergeImports(here.threads, new).conversations, here.archived - back.toSet())
    }

    private fun backupFirst(phone: List<ImportItem>) = imported(restored(emptyList()), phone)

    private fun phoneFirst(phone: List<ImportItem>) =
        restored(imported(After(emptyList(), emptySet()), phone).threads)

    @Test
    fun `with the backup in first, the phone adds only what Echo never had`() {
        val before = restored(emptyList())
        val after = backupFirst(phone)
        assertEquals(before.texts.size + 1, after.texts.size)
        assertEquals(listOf("${idOf(anaya)} true from before Echo false"), after.texts - before.texts.toSet())
    }

    @Test
    fun `with the phone's own texts in first, the end is the same`() {
        assertEquals(backupFirst(phone).texts, phoneFirst(phone).texts)
        assertEquals(setOf(idOf(bank)), backupFirst(phone).archived)
        assertEquals(setOf(idOf(bank)), phoneFirst(phone).archived)
    }

    @Test
    fun `a chat somebody has written in since is not out of sight`() {
        val since = listOf(onPhone(bank, "Final reminder", noon + 9 * day, incoming = true)) + phone
        assertEquals(emptySet<String>(), backupFirst(since).archived)
        assertEquals(emptySet<String>(), phoneFirst(since).archived)
        assertEquals(backupFirst(since).texts, phoneFirst(since).texts)
    }

    @Test
    fun `a muted chat stays away whoever wrote, whichever way round`() {
        bankIsMuted = true
        val since = listOf(onPhone(bank, "Final reminder", noon + 9 * day, incoming = true)) + phone
        assertEquals(setOf(idOf(bank)), backupFirst(since).archived)
        assertEquals(setOf(idOf(bank)), phoneFirst(since).archived)

        val answered = listOf(onPhone(bank, "Paid", noon + 10 * day)) + since
        assertEquals(emptySet<String>(), backupFirst(answered).archived)
        assertEquals(emptySet<String>(), phoneFirst(answered).archived)
    }

    @Test
    fun `an older text the phone has does not bring a chat back`() {
        val older = phone + onPhone(bank, "Welcome to alerts", noon - 9 * day, incoming = true)
        assertEquals(setOf(idOf(bank)), backupFirst(older).archived)
        assertEquals(setOf(idOf(bank)), phoneFirst(older).archived)
    }

    @Test
    fun `two that say the same thing both come back, though the phone has only one`() {
        val one = phone.drop(1)
        assertEquals(2, phoneFirst(one).threads.first { it.id == idOf(anaya) }.messages.count { it.body == "ok" })
        assertEquals(backupFirst(one).texts, phoneFirst(one).texts)
    }

    @Test
    fun `restoring again changes nothing, and takes no star off`() {
        val once = phoneFirst(phone).threads.map { t ->
            // Starred here since, and not in the backup.
            t.copy(messages = t.messages.map { if (it.body == "from before Echo") it.copy(starred = true) else it }.toMutableList())
        }
        val items = MessageStore.datedAsHere(once, Restore.toImportItems(backup.conversations))
        val again = MessageStore.mergeImports(once, items)
        assertEquals(0, again.added)
        assertTrue(again.touched.isEmpty())
        assertEquals(4, again.conversations.sumOf { t -> t.messages.count { it.starred } })
    }

    @Test
    fun `a star that comes back is saved`() {
        // Nothing else in this thread is new, and an import writes only what it says it touched.
        val here = listOf(thread(anaya, kept(anaya, "home?", noon, incoming = true)))
        val star = Restore.toImportItems(listOf(thread(anaya, kept(anaya, "home?", noon, incoming = true, starred = true))))
        val result = MessageStore.mergeImports(here, star)
        assertEquals(1, result.added)
        assertEquals(setOf(idOf(anaya)), result.touched)
        assertTrue(result.conversations.single().messages.single().starred)
        assertTrue("the copy that is in use is left alone", here.single().messages.none { it.starred })
    }
}
