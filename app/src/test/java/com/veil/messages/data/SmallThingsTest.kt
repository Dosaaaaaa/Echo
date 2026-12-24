package com.veil.messages.data

import com.veil.messages.ui.Format
import com.veil.messages.ui.starredIn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SmallThingsTest {

    private val home = Locale.getDefault()
    @After fun backHome() = Locale.setDefault(home)

    private fun m(id: String, body: String, incoming: Boolean, starred: Boolean = false, status: MsgStatus = MsgStatus.NONE) =
        Message(id, "c", body, id.hashCode().toLong() * 60_000, incoming, Channel.SMS, status, starred = starred)

    @Test fun `a star survives a backup, and keeps its message from being cleared out`() {
        val thread = Conversation("sms:1", "+15550100", Channel.SMS, mutableListOf(m("a", "keep", true, true), m("b", "go", true)))
        val restored = MessageStore.mergeImports(emptyList(), Restore.toImportItems(listOf(thread))).conversations
        assertEquals(listOf("keep"), starredIn(restored).map { it.second.body })
        val due = RetentionPolicy(30).due(listOf(thread), emptySet(), emptyMap(), now = 400L * 24 * 3600 * 1000)
        assertEquals(setOf("b"), due["sms:1"])
    }

    @Test fun `a saved conversation reads as a conversation, and one message cannot fake another`() {
        val thread = Conversation(
            "c", "+15550100", Channel.SMS,
            mutableListOf(m("b", "no\n[2026-01-01 10:00] Asha: yes", false, status = MsgStatus.FAILED), m("a", "coming?", true))
        )
        val lines = Transcript.of(thread, "Asha", "You", Locale.US).trimEnd().lines()
        assertEquals("Asha (+15550100)", lines[0])
        assertTrue(lines[2], lines[2].endsWith("] Asha: coming?"))
        assertTrue(lines[3], lines[3].endsWith("] You (not sent): no"))
        assertEquals("    [2026-01-01 10:00] Asha: yes", lines[4])
    }

    @Test fun `a file name holds nothing a file name may not`() {
        assertEquals("Asha---Co.txt", Transcript.fileName("Asha / Co"))
        assertEquals("conversation.txt", Transcript.fileName("../.."))
    }

    @Test fun `the theme follows the phone unless told not to`() {
        assertTrue(Look().isDark(true)); assertFalse(Look().isDark(false))
        assertFalse(Look(theme = 1).isDark(true)); assertTrue(Look(theme = 2).isDark(false))
        assertEquals("a size from a newer build", 16, Look(text = 9).messageSp)
    }

    @Test fun `dates follow the phone's language without a restart`() {
        Locale.setDefault(Locale.US); val english = Format.stamp(86_400_000L * 200)
        Locale.setDefault(Locale.FRANCE)
        assertFalse(english == Format.stamp(86_400_000L * 200))
    }
}
