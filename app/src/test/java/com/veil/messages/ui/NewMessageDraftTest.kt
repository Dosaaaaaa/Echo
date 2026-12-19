package com.veil.messages.ui

import org.junit.Assert.assertEquals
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
}
