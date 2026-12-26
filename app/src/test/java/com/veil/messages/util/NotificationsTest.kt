package com.veil.messages.util

import com.veil.messages.data.Channel
import com.veil.messages.data.Conversation
import com.veil.messages.data.Message
import com.veil.messages.data.MessageStore
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.PhoneNumbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which messages a thread puts in the shade.
 *
 * The bug this replaces was quiet and total: the style was rebuilt from scratch with one
 * `addMessage` per arrival, so three texts in a row showed only the third and the first two
 * were never seen at all. Only the selection is tested here — everything around it is
 * `NotificationCompat`, which needs a device.
 */
class NotificationsTest {

    private fun msg(
        body: String,
        timestamp: Long,
        incoming: Boolean = true,
        read: Boolean = false
    ) = Message(
        id = "$body-$timestamp",
        conversationId = "SMS:9900012345",
        body = body,
        timestamp = timestamp,
        incoming = incoming,
        channel = Channel.SMS,
        status = if (incoming) MsgStatus.NONE else MsgStatus.SENT,
        read = read
    )

    private fun bodies(messages: List<Message>) = messages.map { it.body }

    @Test
    fun `three texts in a row all survive`() {
        val thread = listOf(msg("one", 100), msg("two", 200), msg("three", 300))
        assertEquals(listOf("one", "two", "three"), bodies(Notifications.shadeMessages(thread)))
    }

    @Test
    fun `messages already read are left where they are`() {
        // Putting a text someone has read and dismissed back on their screen is its own small
        // betrayal, so the notification carries what was missed and nothing else.
        val thread = listOf(
            msg("read last week", 100, read = true),
            msg("read yesterday", 200, read = true),
            msg("new", 300)
        )
        assertEquals(listOf("new"), bodies(Notifications.shadeMessages(thread)))
    }

    @Test
    fun `your own replies are not in the shade`() {
        val thread = listOf(
            msg("theirs", 100),
            msg("mine", 200, incoming = false, read = true),
            msg("theirs again", 300)
        )
        assertEquals(listOf("theirs", "theirs again"), bodies(Notifications.shadeMessages(thread)))
    }

    @Test
    fun `a burst keeps the newest, not the oldest`() {
        val thread = (1..20).map { msg("m$it", it * 100L) }
        val shown = Notifications.shadeMessages(thread, limit = 6)
        assertEquals(6, shown.size)
        assertEquals("m20", shown.last().body)
        assertEquals("the oldest of the six comes first", "m15", shown.first().body)
    }

    @Test
    fun `messages come out oldest first whatever order the store held them in`() {
        // MessagingStyle renders in the order it is given, and a conversation read bottom-to-top
        // is worse than no stacking at all.
        val thread = listOf(msg("third", 300), msg("first", 100), msg("second", 200))
        assertEquals(listOf("first", "second", "third"), bodies(Notifications.shadeMessages(thread)))
    }

    @Test
    fun `a thread with nothing unread shows nothing`() {
        val thread = listOf(msg("seen", 100, read = true), msg("also seen", 200, read = true))
        assertTrue(Notifications.shadeMessages(thread).isEmpty())
    }

    @Test
    fun `an empty thread is not a crash`() {
        assertTrue(Notifications.shadeMessages(emptyList()).isEmpty())
    }

    // --- Which notification is which -----------------------------------------------------

    @Test
    fun `one person has one notification however their number is spelled`() {
        // The identity rule the threads themselves follow. An id taken from the address text
        // meant the arrival posted one notification and opening the conversation cancelled a
        // different one, leaving read messages standing in the shade.
        assertEquals(Notifications.threadId("+919900012345"), Notifications.threadId("9900012345"))
        assertEquals(Notifications.threadId("+91 99000 12345"), Notifications.threadId("9900012345"))
    }

    @Test
    fun `two people do not share a notification`() {
        assertNotEquals(Notifications.threadId("9900012345"), Notifications.threadId("9900012346"))
        assertNotEquals(Notifications.threadId("VM-ALERTS"), Notifications.threadId("VM-BILLS"))
    }

    @Test
    fun `a picture-message notice never takes a conversation's place`() {
        // Both are keyed on the same person, so the namespacing is the only thing keeping the
        // "Echo can't open this" notice from replacing their actual messages.
        assertNotEquals(Notifications.mmsId("+919900012345"), Notifications.threadId("+919900012345"))
        assertEquals(Notifications.mmsId("+919900012345"), Notifications.mmsId("9900012345"))
    }

    @Test
    fun `a notice that a text was not sent stands beside the conversation`() {
        // Under the conversation's own id, the next text from that person would take its place, and
        // whoever sent the reply would never hear that it had failed.
        val anaya = "+919900012345"
        assertNotEquals(Notifications.unsentId(anaya), Notifications.threadId(anaya))
        assertNotEquals(Notifications.unsentId(anaya), Notifications.mmsId(anaya))
        assertEquals(Notifications.unsentId("+919900012345"), Notifications.unsentId("9900012345"))
    }

    // --- Which code the copy button offers ------------------------------------------------

    @Test
    fun `the code survives a second text arriving after it`() {
        // Banks split this across two messages constantly. Reading only the newest would put
        // the copy button up and take it away again before it could be pressed.
        assertEquals(
            "483920",
            Notifications.codeFor(
                listOf("483920 is your OTP", "Never share this code with anyone")
            )
        )
    }

    @Test
    fun `the newest code wins when there are two`() {
        assertEquals(
            "771204",
            Notifications.codeFor(listOf("483920 is your OTP", "771204 is your OTP"))
        )
    }

    @Test
    fun `a thread with no code offers no button`() {
        assertNull(Notifications.codeFor(listOf("are you free later?", "or tomorrow?")))
        assertNull(Notifications.codeFor(emptyList()))
    }

    // --- What the summary counts -------------------------------------------------------

    private fun thread(title: String, vararg messages: Message) = Conversation(
        MessageStore.conversationId(Channel.SMS, title), title, Channel.SMS, messages.toMutableList()
    )

    @Test
    fun `a blocked number's unread texts are not in the summary`() {
        // They are stored unread and wait in Spam. Counted here, the next unlock put up
        // "3 new messages" about a number whose block is a promise of no notification.
        val threads = listOf(
            thread("+14155550133", msg("one", 100), msg("two", 200), msg("three", 300)),
            thread("+919900012345", msg("hello", 400))
        )
        val blocked = setOf(PhoneNumbers.key("+14155550133"))
        assertEquals(1 to 1, Notifications.unreadInInbox(threads, blocked))
        assertEquals("and they come back with the unblock", 4 to 2, Notifications.unreadInInbox(threads, emptySet()))
    }

    @Test
    fun `nothing unread in the inbox leaves nothing to summarise, whatever waits in Spam`() {
        // Zero threads is what takes the summary down. While Spam was counted it could never
        // reach zero, so reading everything in the inbox left the notification standing.
        val threads = listOf(
            thread("+14155550133", msg("one", 100)),
            thread("+919900012345", msg("hello", 400, read = true))
        )
        assertEquals(0 to 0, Notifications.unreadInInbox(threads, setOf(PhoneNumbers.key("+14155550133"))))
    }

    @Test
    fun `muted and archived threads are not in the summary`() {
        val threads = listOf(
            thread("+14155550133", msg("one", 100), msg("two", 200)),
            thread("+919900012345", msg("hello", 400)),
            thread("VM-ALERTS", msg("your statement", 500))
        )
        assertEquals(
            1 to 1,
            Notifications.unreadInInbox(
                threads, blocked = emptySet(),
                archived = setOf(threads[1].id), muted = setOf(PhoneNumbers.key("+1 415 555 0133"))
            )
        )
    }

    @Test
    fun `a notification just posted counts even if the shade has not caught up`() {
        // Counted as nothing, it cancelled the summary, and the summary took it down.
        assertEquals(1 to 1, Notifications.countStanding(emptyMap(), 7 to 1))
        assertEquals("a second thread", 3 to 2, Notifications.countStanding(mapOf(8 to 2), 7 to 1))
        assertEquals("a stale copy is replaced", 3 to 1, Notifications.countStanding(mapOf(7 to 2), 7 to 3))
        assertEquals(0 to 0, Notifications.countStanding(emptyMap(), null))
    }
}
