package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The backup file is the only copy of a user's history that ever leaves the device, and the
 * only route back if the phone is lost — so the format is worth pinning down before anything
 * depends on it. These cover the shape of the file, not the restore merge (that arrives with
 * S02 and gets its own tests).
 *
 * [Backup.snapshot] is not covered here: it reads the live stores, which need `SecureStore`
 * and therefore an Android context. Everything below drives [Backup.encode] / [Backup.decode]
 * with a hand-built payload, which is where the format actually lives.
 */
class BackupTest {

    private val passphrase = "correct horse battery staple"

    private fun msg(
        convoId: String,
        body: String,
        timestamp: Long,
        incoming: Boolean = true,
        status: MsgStatus = MsgStatus.NONE,
        read: Boolean = true
    ) = Message(
        id = "$convoId-$timestamp",
        conversationId = convoId,
        body = body,
        timestamp = timestamp,
        incoming = incoming,
        channel = Channel.SMS,
        status = status,
        read = read
    )

    /** A payload with every store type populated, including the fields that are easy to drop. */
    private fun fullPayload(): BackupPayload {
        val a = MessageStore.conversationId(Channel.SMS, "+919900012345")
        val b = MessageStore.conversationId(Channel.SMS, "VM-ALERTS")
        return BackupPayload(
            exportedAt = 1_756_000_000_000L,
            appVersion = "1.13-echo",
            conversations = listOf(
                Conversation(
                    id = a, title = "+919900012345", channel = Channel.SMS,
                    messages = mutableListOf(
                        msg(a, "are we still on for tomorrow?", 1_755_000_000_000L),
                        msg(a, "yes — 7pm", 1_755_000_060_000L, incoming = false, status = MsgStatus.SENT),
                        msg(a, "booked", 1_755_000_120_000L, read = false)
                    )
                ),
                Conversation(
                    id = b, title = "VM-ALERTS", channel = Channel.SMS,
                    messages = mutableListOf(msg(b, "483920 is your one-time code.", 1_755_000_200_000L))
                )
            ),
            contacts = listOf(
                Contact("c1", "Anaya Rao", "+919900012345"),
                Contact("c2", "Vikram Shet", "+919900067890")
            ),
            pinned = listOf("9900012345"),
            blocked = listOf("vm-alerts"),
            muted = listOf("9900067890"),
            archived = listOf(b),
            quickReplies = listOf("On my way", "Can't talk right now"),
            drafts = mapOf(a to "half a sentence that was never sent")
        )
    }

    @Test
    fun `every store type survives a round trip`() {
        val original = fullPayload()
        val restored = Backup.decode(Backup.encode(original, passphrase), passphrase)

        assertEquals(original.exportedAt, restored.exportedAt)
        assertEquals(original.appVersion, restored.appVersion)
        assertEquals(original.contacts, restored.contacts)
        assertEquals(original.pinned, restored.pinned)
        assertEquals(original.blocked, restored.blocked)
        assertEquals(original.muted, restored.muted)
        assertEquals(original.archived, restored.archived)
        assertEquals(original.quickReplies, restored.quickReplies)
        assertEquals(original.drafts, restored.drafts)
        assertEquals(original.conversations.size, restored.conversations.size)
        assertEquals(original.messageCount, restored.messageCount)
    }

    @Test
    fun `message fields that are easy to lose survive a round trip`() {
        val restored = Backup.decode(Backup.encode(fullPayload(), passphrase), passphrase)
        val thread = restored.conversations.first { it.title == "+919900012345" }

        assertEquals("thread id", fullPayload().conversations.first().id, thread.id)
        assertEquals("message order", listOf(
            "are we still on for tomorrow?", "yes — 7pm", "booked"
        ), thread.messages.map { it.body })

        val outgoing = thread.messages.first { !it.incoming }
        assertEquals("direction", false, outgoing.incoming)
        assertEquals("delivery status", MsgStatus.SENT, outgoing.status)
        assertEquals("channel", Channel.SMS, outgoing.channel)

        assertEquals("unread flag", 1, thread.messages.count { !it.read })
        assertEquals("unread count is rebuilt", 1, thread.unreadCount)
    }

    @Test
    fun `a backup written before blocking existed reads as nobody blocked`() {
        // Every backup made before S09 lacks the field entirely. It has to read, and read as
        // an empty list, or a restore from any of them would be refused.
        val older = """{"exportedAt":1,"appVersion":"1.13-echo","pinned":["9900012345"]}"""
        val payload = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(BackupPayload.serializer(), older)
        assertEquals(listOf("9900012345"), payload.pinned)
        assertEquals(emptyList<String>(), payload.blocked)
    }

    @Test
    fun `an empty archive round trips`() {
        val empty = BackupPayload(exportedAt = 1L, appVersion = "1.13-echo")
        val restored = Backup.decode(Backup.encode(empty, passphrase), passphrase)
        assertEquals(0, restored.messageCount)
        assertTrue(restored.conversations.isEmpty())
        assertTrue(restored.contacts.isEmpty())
    }

    @Test
    fun `the wrong passphrase is refused`() {
        val bytes = Backup.encode(fullPayload(), passphrase)
        try {
            Backup.decode(bytes, "correct horse battery stapl")
            fail("a wrong passphrase should not decode")
        } catch (e: BackupError.WrongPassphrase) {
            // expected
        }
    }

    @Test
    fun `a short passphrase is refused before anything is written`() {
        try {
            Backup.encode(fullPayload(), "short")
            fail("a passphrase under the minimum should be refused")
        } catch (e: BackupError.PassphraseTooShort) {
            // expected
        }
    }

    @Test
    fun `a newer format version is refused rather than half read`() {
        val bytes = Backup.encode(fullPayload(), passphrase)
        val forged = String(bytes).replace("\"version\":1", "\"version\":2").toByteArray()
        try {
            Backup.decode(forged, passphrase)
            fail("a future format version should be refused")
        } catch (e: BackupError.UnsupportedVersion) {
            assertEquals(2, e.found)
            assertEquals(Backup.VERSION, e.supported)
        }
    }

    @Test
    fun `a truncated file is refused`() {
        val bytes = Backup.encode(fullPayload(), passphrase)
        try {
            Backup.decode(bytes.copyOf(bytes.size / 2), passphrase)
            fail("a truncated file should be refused")
        } catch (e: BackupError) {
            // Any typed failure is fine — the point is that it is not a crash.
        }
    }

    @Test
    fun `altered ciphertext is refused`() {
        val bytes = Backup.encode(fullPayload(), passphrase)
        val text = String(bytes)
        // Flip a character inside the base64 payload, well past the header.
        val start = text.indexOf("\"payload\":\"") + 11
        val altered = text.substring(0, start + 20) +
            (if (text[start + 20] == 'A') 'B' else 'A') +
            text.substring(start + 21)
        try {
            Backup.decode(altered.toByteArray(), passphrase)
            fail("altered ciphertext should be refused")
        } catch (e: BackupError) {
            // expected — GCM's tag catches it
        }
    }

    @Test
    fun `something that is not a backup is refused`() {
        listOf("", "{}", "not json at all", """{"format":"something-else","version":1}""")
            .forEach { text ->
                try {
                    Backup.decode(text.toByteArray(), passphrase)
                    fail("'$text' should not decode as a backup")
                } catch (e: BackupError.NotABackup) {
                    // expected
                } catch (e: BackupError.Corrupt) {
                    // also acceptable: it looked like an envelope but wasn't usable
                }
            }
    }

    @Test
    fun `the header can be read without the passphrase`() {
        val header = Backup.peek(Backup.encode(fullPayload(), passphrase))
        assertEquals(Backup.VERSION, header?.version)
        assertEquals(true, header?.readable)

        assertNull("a non-backup has no header", Backup.peek("not a backup".toByteArray()))
    }

    @Test
    fun `two exports of the same data differ`() {
        val payload = fullPayload()
        val first = Backup.encode(payload, passphrase)
        val second = Backup.encode(payload, passphrase)

        // A fresh salt and nonce every time. Identical bytes would mean one of them was
        // reused, which for GCM is the failure that leaks plaintext.
        assertNotEquals(String(first), String(second))

        // Both still decode to the same thing.
        assertEquals(
            Backup.decode(first, passphrase).messageCount,
            Backup.decode(second, passphrase).messageCount
        )
    }

    @Test
    fun `the passcode is never carried in a backup`() {
        // A backup travels off the device; the locker's hash must not travel with it.
        val text = String(Backup.encode(fullPayload(), passphrase))
        listOf("lock_pin_hash", "lock_pin_salt", "lock_pin_kdf").forEach {
            assertTrue("'$it' must not appear in a backup", !text.contains(it))
        }
    }
}
