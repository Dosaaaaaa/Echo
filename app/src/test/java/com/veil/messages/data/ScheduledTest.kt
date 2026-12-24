package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a scheduled text goes, and when it must not. The two ways to be wrong are sending it twice
 * and sending it at an hour nobody chose, and both happen to someone else's phone.
 */
class ScheduledTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    private fun text(id: String, sendAt: Long, attempted: Boolean = false, told: Boolean = false) =
        ScheduledMessage(id, "SMS:1", "+15550100", "hello $id", sendAt, 2, attempted, told)

    @Test
    fun `a text goes at its time and not before`() {
        assertFalse(text("a", now + 1).isDue(now))
        assertTrue(text("a", now).isDue(now))
        assertTrue(text("a", now - 9 * minute).isDue(now))
    }

    @Test
    fun `a phone that was off for six hours still sends, and after that asks`() {
        val edge = text("a", now - Scheduled.TOO_LATE)
        assertTrue(edge.isDue(now))
        assertFalse(edge.isDue(now + 1))
        assertTrue(edge.isHeld(now + 1))
    }

    @Test
    fun `a text that may already have gone is never sent by the clock again`() {
        val claimed = text("a", now, attempted = true)
        assertFalse(claimed.isDue(now))
        assertFalse(claimed.isDue(now + minute))
        assertTrue(claimed.isHeld(now))
    }

    @Test
    fun `the next alarm is for the soonest text`() {
        assertNull(emptyList<ScheduledMessage>().nextWake(now))
        assertEquals(now + 5, listOf(text("a", now + 9), text("b", now + 5)).nextWake(now))
    }

    @Test
    fun `a held text wakes Echo once, to say so, and then leaves the clock alone`() {
        val missed = text("a", now - Scheduled.TOO_LATE - 1)
        assertEquals(missed.sendAt, listOf(missed).nextWake(now))
        assertNull(listOf(missed.copy(told = true)).nextWake(now))
        assertEquals(now + 5, listOf(missed.copy(told = true), text("b", now + 5)).nextWake(now))
    }

    @Test
    fun `changing the time replaces a text instead of adding one`() {
        val list = listOf(text("a", now + 1), text("b", now + 2)).with(text("a", now + 3))
        assertEquals(listOf("b", "a"), list.map { it.id })
    }

    @Test
    fun `everything about a text survives being written down`() {
        val list = listOf(text("a", now, attempted = true, told = true), text("b", now + 1))
        assertEquals(list, decodeScheduled(encodeScheduled(list)))
    }

    @Test
    fun `a list that cannot be read sends nothing`() {
        assertTrue(decodeScheduled(null).isEmpty())
        assertTrue(decodeScheduled("not json").isEmpty())
    }
}
