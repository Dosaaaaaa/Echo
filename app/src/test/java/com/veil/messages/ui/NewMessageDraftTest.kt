package com.veil.messages.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The state a New Message screen writes into — see [NewMessageDraft].
 *
 * What survives a lock is not reachable from here: that the screen and its back-stack entry
 * share one draft is wiring in `MainActivity`, and the screen being thrown away and rebuilt
 * around it is Compose's doing. What these pin is the part that moved out of the screen with
 * it — the prefill is read the way the screen always read it.
 */
class NewMessageDraftTest {

    @Test
    fun `prefilled numbers become chips, trimmed and without blanks or repeats`() {
        val draft = NewMessageDraft(listOf(" 9900012345 ", "", "9900012345", "  ", "VM-ALERTS"))
        assertEquals(listOf("9900012345", "VM-ALERTS"), draft.recipients.toList())
        assertEquals("", draft.number.value)
    }

    @Test
    fun `a prefilled body is the message, and no body is an empty one`() {
        assertEquals("On my way", NewMessageDraft(initialBody = "On my way").body.value)
        assertEquals("", NewMessageDraft().body.value)
    }

    private val anaya = "+919900012345"
    private val vikram = "+919900067890"

    @Test
    fun `the same link finds the message it opened, whatever has been written in it since`() {
        val draft = NewMessageDraft(listOf(anaya), "Hello")
        draft.body.value = "Hello, are you free later"
        assertTrue(draft.answers(listOf(" $anaya "), "Hello"))
        assertTrue("no body and an empty one are the same", NewMessageDraft(listOf(anaya)).answers(listOf(anaya), ""))
    }

    @Test
    fun `one person's number written another way is still that person`() {
        val draft = NewMessageDraft(listOf(anaya))
        assertTrue(draft.answers(listOf("99000 12345"), null))
        assertFalse(draft.answers(listOf("99000 12346"), null))
    }

    @Test
    fun `a link never lands on a message that has been turned to somebody else`() {
        val changed = NewMessageDraft(listOf(anaya)).apply { recipients.clear(); recipients.add(vikram) }
        val added = NewMessageDraft(listOf(anaya)).apply { recipients.add(vikram) }
        val beingTyped = NewMessageDraft(listOf(anaya)).apply { number.value = "99000" }
        listOf(changed, added, beingTyped).forEach { assertFalse(it.answers(listOf(anaya), null)) }
    }

    @Test
    fun `another person or other words are another message`() {
        val draft = NewMessageDraft(listOf(anaya), "On my way")
        assertFalse(draft.answers(listOf(vikram), "On my way"))
        assertFalse(draft.answers(listOf(anaya, vikram), "On my way"))
        assertFalse(draft.answers(listOf(anaya), "Running late"))
        assertFalse(draft.answers(listOf(anaya), null))
    }
}
