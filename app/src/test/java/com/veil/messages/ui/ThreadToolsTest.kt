package com.veil.messages.ui

import com.veil.messages.data.Channel
import com.veil.messages.data.Message
import com.veil.messages.data.MsgStatus
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadToolsTest {

    private fun m(id: Int, body: String = "text $id", status: MsgStatus = MsgStatus.NONE) =
        Message("m$id", "c", body, id.toLong(), true, Channel.SMS, status)

    @Test fun `search finds every message in order, whatever the case`() {
        val thread = listOf(m(1, "Dinner at 8"), m(2, "ok"), m(3, "which DINNER?"))
        assertEquals(listOf(0, 2), findIn(thread, " dinner "))
        assertTrue(findIn(thread, "  ").isEmpty())
    }

    @Test fun `a thread opens on what is new, or at the end`() {
        val thread = (1..9).map { m(it) }
        assertEquals(3, openingRow(thread, "m4", 9))
        assertEquals("a scheduled text sits under the messages", 9, openingRow(thread, null, 10))
        assertEquals("already deleted", 8, openingRow(thread, "gone", 9))
        assertEquals(0, openingRow(emptyList(), null, 0))
    }

    @Test fun `a new text does not pull someone away from what they are reading`() {
        assertTrue(followsNewRow(lastVisible = 9, rowsBefore = 10, ownRow = false))
        assertFalse(followsNewRow(lastVisible = 4, rowsBefore = 10, ownRow = false))
        assertTrue(followsNewRow(lastVisible = 4, rowsBefore = 10, ownRow = true))
    }

    @Test fun `the delivery time is the first report's, and a retry forgets it`() {
        val sent = m(1, status = MsgStatus.SENT)
        assertEquals(0, sent.deliveredAt)
        val there = sent.reported(MsgStatus.DELIVERED, 50)
        assertEquals(50, there.deliveredAt)
        assertEquals(50, there.reported(MsgStatus.DELIVERED, 90).deliveredAt)
        assertEquals(0, there.reported(MsgStatus.SENDING, 99).deliveredAt)
    }

    @Test fun `a message stored before there was a delivery time still reads`() {
        val old = """{"id":"a","conversationId":"c","body":"hi","timestamp":5,"incoming":false,"channel":"SMS","status":"DELIVERED"}"""
        val read = Json.decodeFromString(Message.serializer(), old)
        assertEquals(MsgStatus.DELIVERED, read.status)
        assertEquals(0, read.deliveredAt)
    }
}
