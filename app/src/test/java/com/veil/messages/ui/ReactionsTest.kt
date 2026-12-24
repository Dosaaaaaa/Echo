package com.veil.messages.ui

import com.veil.messages.data.Channel
import com.veil.messages.data.Message
import com.veil.messages.data.MsgStatus
import com.veil.messages.util.SmsLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading reactions out of texts. The failure that matters is a text that vanishes. */
class ReactionsTest {

    private var clock = 1_000_000_000L
    private fun them(body: String) = message(body, true)
    private fun me(body: String, status: MsgStatus = MsgStatus.SENT) = message(body, false, status)
    private fun message(body: String, incoming: Boolean, status: MsgStatus = MsgStatus.NONE): Message {
        clock += 60_000
        return Message("m$clock", "c", body, clock, incoming, Channel.SMS, status)
    }

    @Test fun `every phone's way of writing one is read`() {
        assertEquals(ParsedReaction("👍", "See you at 8", false), parseReaction("Liked “See you at 8”"))
        assertEquals(ParsedReaction("😂", "a \"quoted\" thing", false), parseReaction("Laughed at \"a \"quoted\" thing\""))
        assertEquals(ParsedReaction("🎉", "Done", false), parseReaction("Reacted 🎉 to “Done”"))
        assertEquals(ParsedReaction("👍", "Done", false), parseReaction("\u200B👍\u200B to “\u200ADone\u200A”"))
        assertEquals(ParsedReaction("❤️", "two\nlines", true), parseReaction("Removed a heart from “two\nlines”"))
    }

    @Test fun `ordinary sentences are left alone`() {
        listOf(
            "Liked it a lot", "I Liked “that”", "Liked an image", "Got to “go”", "Removed the hinge from “Door”",
            "Liked “”", "Reacted badly to “it”"
        ).forEach { assertNull(it, parseReaction(it)) }
    }

    @Test fun `a reaction becomes a badge and leaves the thread`() {
        val said = me("See you at 8"); val like = them("Liked “See you at 8”")
        val thread = readReactions(listOf(said, like))
        assertEquals(listOf(said), thread.shown)
        assertEquals(Reactions(theirs = "👍", texts = setOf(like.id)), thread.on[said.id])
    }

    @Test fun `one that quotes nothing here stays a text`() {
        val list = listOf(me("Hello"), them("Loved “The Crown”"))
        assertEquals(ReadThread(list, emptyMap()), readReactions(list))
    }

    @Test fun `one that failed to send stays a text, where it can be sent again`() {
        val list = listOf(them("Dinner?"), me("Liked \"Dinner?\"", MsgStatus.FAILED))
        assertEquals(list, readReactions(list).shown)
    }

    @Test fun `changing one replaces it, and taking it back clears it`() {
        val said = them("Dinner?")
        val changed = listOf(said, me("Liked \"Dinner?\""), me("Loved \"Dinner?\""))
        assertEquals("❤️", readReactions(changed).on[said.id]?.yours)
        val cleared = readReactions(changed + me("Removed a heart from \"Dinner?\""))
        assertNull(cleared.on[said.id]?.yours)
        assertEquals(listOf(said), cleared.shown)
        assertEquals("deleting the message takes all three with it", 3, cleared.on[said.id]?.texts?.size)
    }

    @Test fun `taking back something never seen stays a text`() {
        val list = listOf(them("Dinner?"), them("Removed a like from “Dinner?”"))
        assertEquals(list, readReactions(list).shown)
    }

    @Test fun `of two messages the same, it means the newest one the other side sent`() {
        val old = me("ok"); val new = me("ok"); val own = them("ok")
        val thread = readReactions(listOf(old, new, own, them("Liked “ok”")))
        assertEquals(setOf(new.id), thread.on.keys)
    }

    @Test fun `a message is not reacted to before it is written`() {
        val like = them("Liked “ok”"); clock += 600_000
        assertTrue(readReactions(listOf(like, me("ok"))).on.isEmpty())
    }

    @Test fun `every reaction is one text, and Echo reads back its own`() {
        val bodies = listOf(
            "ok", "She said \"yes\"", "x".repeat(400), "héllo ".repeat(60), "😀".repeat(90), "नमस्ते ".repeat(30), "a\nb"
        )
        for (body in bodies) for (tapback in Tapback.entries) for (remove in listOf(false, true)) {
            val text = reactionText(tapback, body, remove)
            assertEquals(text, 1, SmsLength.of(text).parts)
            assertFalse(text, Regex("[\\uD800-\\uDBFF](?![\\uDC00-\\uDFFF])").containsMatchIn(text))
            val said = them(body)
            val thread = readReactions(listOf(said, me(reactionText(tapback, body)), me(text)))
            assertEquals(text, listOf(said), thread.shown)
            assertEquals(if (remove) null else tapback.emoji, thread.on[said.id]?.yours)
        }
    }

    @Test fun `a plain message costs what plain text costs`() =
        assertFalse(SmsLength.of(reactionText(Tapback.LIKE, "See you at 8")).unicode)
}
