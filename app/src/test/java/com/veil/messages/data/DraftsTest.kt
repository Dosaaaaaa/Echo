package com.veil.messages.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the text in a thread's composer outlives the thread closing — see [keepsDraft].
 *
 * The case this exists for is the third. Locking empties the store before it takes the chat off
 * the screen, so at the moment the composer is asked what to do with its text, a locked archive
 * reports every thread as missing. Reading "missing" as "deleted" there is how auto-lock used to
 * throw away whatever was being typed.
 */
class DraftsTest {

    @Test
    fun `leaving a thread keeps what was typed in it`() {
        assertTrue(keepsDraft(archiveOpen = true, threadExists = true))
    }

    @Test
    fun `deleting a thread with something half-typed does not bring it back as a draft`() {
        assertFalse(keepsDraft(archiveOpen = true, threadExists = false))
    }

    @Test
    fun `locking with a thread on screen keeps what was typed`() {
        // A locked archive holds no threads, so this thread reads as missing — not deleted.
        assertTrue(keepsDraft(archiveOpen = false, threadExists = false))
    }

    @Test
    fun `a locked archive keeps the draft whatever the store says`() {
        assertTrue(keepsDraft(archiveOpen = false, threadExists = true))
    }
}
