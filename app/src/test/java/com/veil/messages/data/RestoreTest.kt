package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Restoring writes into a store that holds the only copy of someone's history, and it runs
 * against a phone that may already have messages of its own. The rule is merge, never
 * clobber — so these cover what survives, what is skipped, and above all that nothing that
 * was already there is lost.
 *
 * [Restore.apply] itself is not exercised here: it writes through `SecureStore`, which needs
 * an Android context. Everything it decides lives in the pure helpers below and in
 * [MessageStore.mergeImports], which is why both were pulled out.
 */
class RestoreTest {

    private fun msg(
        convoId: String,
        body: String,
        timestamp: Long,
        incoming: Boolean = true,
        status: MsgStatus = MsgStatus.NONE,
        read: Boolean = true,
        subscriptionId: Int = NO_SUBSCRIPTION
    ) = Message(
        id = "$convoId-$body-$timestamp",
        conversationId = convoId,
        body = body,
        timestamp = timestamp,
        incoming = incoming,
        channel = Channel.SMS,
        status = status,
        read = read,
        subscriptionId = subscriptionId
    )

    private fun convo(title: String, vararg messages: Message): Conversation =
        Conversation(
            id = MessageStore.conversationId(Channel.SMS, title),
            title = title,
            channel = Channel.SMS,
            messages = messages.toMutableList()
        )

    private fun backupOf(vararg conversations: Conversation) = conversations.toList()

    // --- Messages ---------------------------------------------------------------------

    @Test
    fun `restoring into an empty store brings everything back`() {
        val a = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val backup = backupOf(
            convo("+919900012345", msg(a, "first", 100), msg(a, "second", 200))
        )

        val result = MessageStore.mergeImports(emptyList(), Restore.toImportItems(backup))

        assertEquals(2, result.added)
        assertEquals(1, result.conversations.size)
        assertEquals(listOf("first", "second"), result.conversations[0].messages.map { it.body })
    }

    @Test
    fun `restoring into a populated store keeps what was already there`() {
        val id = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val onPhone = listOf(
            convo("+919900012345", msg(id, "arrived while the phone was in use", 500))
        )
        val backup = backupOf(convo("+919900012345", msg(id, "older, from the backup", 100)))

        val result = MessageStore.mergeImports(onPhone, Restore.toImportItems(backup))

        assertEquals(1, result.added)
        val bodies = result.conversations.single().messages.map { it.body }
        assertTrue("the phone's own message must survive", bodies.contains("arrived while the phone was in use"))
        assertTrue("the backup's message must arrive", bodies.contains("older, from the backup"))
        assertEquals(2, bodies.size)
    }

    @Test
    fun `restoring the same backup twice changes nothing the second time`() {
        val id = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val backup = backupOf(convo("+919900012345", msg(id, "only once", 100), msg(id, "and this", 200)))
        val items = Restore.toImportItems(backup)

        val first = MessageStore.mergeImports(emptyList(), items)
        val second = MessageStore.mergeImports(first.conversations, items)

        assertEquals(2, first.added)
        assertEquals("a second restore must add nothing", 0, second.added)
        assertEquals(2, second.conversations.single().messages.size)
    }

    @Test
    fun `a message the phone already has is skipped, not duplicated`() {
        val id = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val shared = msg(id, "we both have this", 100)
        val onPhone = listOf(convo("+919900012345", shared))
        val backup = backupOf(convo("+919900012345", shared, msg(id, "only in the backup", 200)))

        val result = MessageStore.mergeImports(onPhone, Restore.toImportItems(backup))

        assertEquals("only the new one", 1, result.added)
        assertEquals(2, result.conversations.single().messages.size)
    }

    @Test
    fun `a thread restores onto the phone's spelling of the same number`() {
        // The phone knows them bare; the backup has the full international form. Both must
        // land in one thread rather than splitting the person in two.
        val bare = MessageStore.conversationId(Channel.SMS, "9900012345")
        val onPhone = listOf(convo("9900012345", msg(bare, "from the phone", 500)))
        val backup = backupOf(convo("+919900012345", msg(bare, "from the backup", 100)))

        val result = MessageStore.mergeImports(onPhone, Restore.toImportItems(backup))

        assertEquals("one thread, not two", 1, result.conversations.size)
        assertEquals(2, result.conversations.single().messages.size)
        assertEquals(
            "the fuller number wins as the reply address",
            "+919900012345", result.conversations.single().title
        )
    }

    @Test
    fun `delivery state and unread survive a restore`() {
        val id = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val backup = backupOf(
            convo(
                "+919900012345",
                msg(id, "never went out", 100, incoming = false, status = MsgStatus.FAILED),
                msg(id, "not seen yet", 200, read = false)
            )
        )

        val restored = MessageStore.mergeImports(emptyList(), Restore.toImportItems(backup))
            .conversations.single()

        assertEquals(
            "a failed send must not come back as sent",
            MsgStatus.FAILED, restored.messages.first { !it.incoming }.status
        )
        assertEquals("the unread badge must survive", 1, restored.unreadCount)
    }

    @Test
    fun `the SIM a message arrived on is deliberately left behind`() {
        // A subscription id names a SIM slot on the phone that wrote the file, and the platform
        // reassigns those — a different handset, or the same one after the SIM was reseated,
        // gives that number a different id. Carried across, it would send replies down a line
        // the user never chose, or one that isn't there any more.
        val id = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val backup = backupOf(convo("+919900012345", msg(id, "on SIM two", 100, subscriptionId = 2)))

        val restored = MessageStore.mergeImports(emptyList(), Restore.toImportItems(backup))
            .conversations.single()

        assertEquals(NO_SUBSCRIPTION, restored.messages.single().subscriptionId)
        assertEquals(
            "so the thread falls back to the default line until a real message arrives",
            NO_SUBSCRIPTION, restored.replySubscriptionId
        )
    }

    @Test
    fun `the SMS importer's behaviour is unchanged by the new fields`() {
        // SmsImporter builds ImportItem without status or read. An outgoing message it finds
        // in the provider has been sent, and history it imports is already read — both were
        // true before restore existed and must stay true.
        val items = listOf(
            ImportItem(Channel.SMS, "+919900012345", "sent earlier", 100, incoming = false),
            ImportItem(Channel.SMS, "+919900012345", "received earlier", 200, incoming = true)
        )

        val messages = MessageStore.mergeImports(emptyList(), items).conversations.single().messages

        assertEquals(MsgStatus.SENT, messages.first { !it.incoming }.status)
        assertEquals(MsgStatus.NONE, messages.first { it.incoming }.status)
        assertTrue("imported history is read", messages.all { it.read })
    }

    // --- Pins, quick replies, drafts ---------------------------------------------------

    @Test
    fun `quick replies are unioned, this phone's first`() {
        val merged = Restore.mergeQuickReplies(
            current = listOf("On my way", "Running late"),
            incoming = listOf("Running late", "Call you back", "  ", "On my way")
        )
        assertEquals(listOf("On my way", "Running late", "Call you back"), merged)
    }

    @Test
    fun `a draft on the phone is never overwritten by one from a backup`() {
        val toAdd = Restore.draftsToAdd(
            current = mapOf("a" to "half typed, right now", "b" to ""),
            incoming = mapOf("a" to "stale, from the file", "b" to "restored", "c" to "also restored")
        )
        assertFalse("must not clobber a live draft", toAdd.containsKey("a"))
        assertEquals(mapOf("b" to "restored", "c" to "also restored"), toAdd)
    }

    @Test
    fun `blank drafts in a backup are ignored`() {
        val toAdd = Restore.draftsToAdd(current = emptyMap(), incoming = mapOf("a" to "   ", "b" to "real"))
        assertEquals(mapOf("b" to "real"), toAdd)
    }

    // --- Reporting ---------------------------------------------------------------------

    @Test
    fun `the summary names only what changed`() {
        assertEquals(
            "Restored 3 messages and 1 contact.",
            Restore.Result(messagesAdded = 3, contactsAdded = 1).summary
        )
        assertEquals(
            "Restored 1 message. Skipped 12 already here.",
            Restore.Result(messagesAdded = 1, messagesSkipped = 12).summary
        )
        assertEquals(
            "Restored 2 messages, 1 pinned thread and 3 quick replies.",
            Restore.Result(messagesAdded = 2, pinsAdded = 1, quickRepliesAdded = 3).summary
        )
        assertEquals(
            "Restored 1 pinned thread and 2 blocked numbers.",
            Restore.Result(pinsAdded = 1, blockedAdded = 2).summary
        )
    }

    @Test
    fun `a restore that adds nothing says so plainly`() {
        assertTrue(Restore.Result(messagesSkipped = 40).addedNothing)
        assertFalse("a block restored is something added", Restore.Result(blockedAdded = 1).addedNothing)
        assertEquals(
            "Everything in that backup was already here — nothing changed.",
            Restore.Result(messagesSkipped = 40).summary
        )
        assertEquals("That backup was empty — nothing changed.", Restore.Result().summary)
    }

    // --- End to end through the file format --------------------------------------------

    @Test
    fun `a backup written by export restores through the merge`() {
        val id = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val payload = BackupPayload(
            exportedAt = 1L,
            appVersion = "1.13-echo",
            conversations = backupOf(
                convo("+919900012345", msg(id, "written out", 100), msg(id, "and back", 200))
            ),
            pinned = listOf("9900012345"),
            quickReplies = listOf("Call you back")
        )

        val passphrase = "a long enough passphrase"
        val decoded = Backup.decode(Backup.encode(payload, passphrase), passphrase)
        val result = MessageStore.mergeImports(emptyList(), Restore.toImportItems(decoded.conversations))

        assertEquals(2, result.added)
        assertEquals(listOf("written out", "and back"), result.conversations.single().messages.map { it.body })
        assertEquals(listOf("9900012345"), decoded.pinned)
    }

    @Test
    fun `a thread is put away again unless something since has taken it out`() {
        // One that has gone on is in the inbox because someone wrote. A month-old file has no
        // business putting that text out of sight.
        val heard = { _: String -> true }
        val anaya = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val bank = MessageStore.conversationId(Channel.SMS, "VM-ALERTS")
        val backup = backupOf(convo("+919900012345", msg(anaya, "a", 1)), convo("VM-ALERTS", msg(bank, "b", 2)))
        val items = Restore.toImportItems(backup)
        val archived = listOf(anaya, bank, "SMS:5550000000")
        assertEquals(listOf(anaya, bank), Restore.archivesToAdd(backup, items, archived, heard))

        val wentOn = convo("+919900012345", msg(anaya, "a", 1), msg(anaya, "are you there?", 3))
        assertEquals(listOf(bank), Restore.archivesToAdd(listOf(wentOn, backup.last()), items, archived, heard))
        // From somebody muted it never came back, so it is not kept out now. An answer is another matter.
        val muted = { address: String -> address != "+919900012345" }
        assertEquals(listOf(anaya, bank), Restore.archivesToAdd(listOf(wentOn, backup.last()), items, archived, muted))
        val answered = convo("+919900012345", msg(anaya, "a", 1), msg(anaya, "yes", 4, incoming = false))
        assertEquals(listOf(bank), Restore.archivesToAdd(listOf(answered, backup.last()), items, archived, muted))
        assertFalse(Restore.Result(archivedAdded = 1).addedNothing)
        assertFalse(Restore.Result(mutedAdded = 1).addedNothing)
    }
}
