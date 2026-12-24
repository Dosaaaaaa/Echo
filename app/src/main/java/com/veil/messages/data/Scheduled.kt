package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A text written now, to go out at [sendAt]. */
@Serializable
data class ScheduledMessage(
    val id: String,
    val conversationId: String,
    val address: String,
    val body: String,
    val sendAt: Long,
    /** The line the thread was on when this was written. A locked archive cannot be asked later. */
    val subscriptionId: Int = NO_SUBSCRIPTION,
    /**
     * Set, on disk, just before the text is handed to the radio. Finding it still set later means
     * Echo stopped in between and cannot know whether the text went.
     */
    val attempted: Boolean = false,
    /** Whether its owner has been told it is not going by itself. */
    val told: Boolean = false
) {
    /**
     * Whether this waits for a person rather than the clock: it may already have gone, or it is
     * so late that the moment it was written for has passed.
     */
    fun isHeld(now: Long): Boolean = attempted || now - sendAt > Scheduled.TOO_LATE

    fun isDue(now: Long): Boolean = sendAt <= now && !isHeld(now)
}

/**
 * Texts waiting for their time.
 *
 * **These sit outside the passcode**, with the drafts, under the phone's own key. They have to:
 * eight in the morning comes whether or not Echo has been unlocked, and a text sealed with the
 * archive could not be read to be sent.
 *
 * Two rules decide everything else here:
 *
 *  - **Never twice.** [claim] marks a text on disk before the radio is given it, and a claimed
 *    text is never sent by the clock again. A crash at the wrong moment leaves a question for its
 *    owner instead of a second copy for whoever it was written to.
 *  - **Never absurdly late.** A phone that was off sends what it missed when it comes back, but
 *    only within [TOO_LATE]. "Good morning" should not arrive at night without being asked.
 *
 * Not in backups. The same text restored on a second phone would go out from both.
 */
object Scheduled {

    /** How late a text may still go without asking. */
    const val TOO_LATE = 6 * 60 * 60 * 1000L

    private const val KEY = "scheduled_v1"
    private val lock = Any()

    private val _messages = MutableStateFlow(load())
    val messages: StateFlow<List<ScheduledMessage>> = _messages.asStateFlow()

    /** Re-reads from storage (call once after [SecureStore] is initialised). */
    fun refresh() { _messages.value = load() }

    /** False if it did not reach the disk, and then it is not scheduled. */
    fun add(message: ScheduledMessage): Boolean = update { it.with(message) }

    /** Takes one for sending. Null if it is gone, or could not be marked first. */
    fun claim(id: String): ScheduledMessage? = synchronized(lock) {
        val found = _messages.value.firstOrNull { it.id == id } ?: return null
        val claimed = found.copy(attempted = true)
        if (update { it.with(claimed) }) claimed else null
    }

    fun remove(id: String): Boolean = update { list -> list.filterNot { it.id == id } }

    /** Cancels everything waiting in a thread, and returns it so that an undo can put it back. */
    fun removeThread(conversationId: String): List<ScheduledMessage> = synchronized(lock) {
        val gone = _messages.value.filter { it.conversationId == conversationId }
        if (gone.isNotEmpty()) update { it - gone.toSet() }
        gone
    }

    fun markTold(ids: Set<String>): Boolean =
        update { list -> list.map { if (it.id in ids) it.copy(told = true) else it } }

    private fun load(): List<ScheduledMessage> = decodeScheduled(SecureStore.getString(KEY))

    /** The disk first: a text shown as scheduled that would not survive a restart is a lie. */
    private fun update(change: (List<ScheduledMessage>) -> List<ScheduledMessage>): Boolean =
        synchronized(lock) {
            val updated = change(_messages.value)
            if (updated == _messages.value) return true
            if (!SecureStore.putStringNow(KEY, encodeScheduled(updated))) return false
            _messages.value = updated
            true
        }
}

// Outside the object on purpose: it reads SecureStore as it starts, and these run in a JVM test.

private val scheduledJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal fun encodeScheduled(list: List<ScheduledMessage>): String =
    scheduledJson.encodeToString(ListSerializer(ScheduledMessage.serializer()), list)

internal fun decodeScheduled(raw: String?): List<ScheduledMessage> = raw?.let {
    runCatching { scheduledJson.decodeFromString(ListSerializer(ScheduledMessage.serializer()), it) }.getOrNull()
}.orEmpty()

/** With [message] in it, in place of any earlier version of itself, soonest first. */
internal fun List<ScheduledMessage>.with(message: ScheduledMessage): List<ScheduledMessage> =
    (filterNot { it.id == message.id } + message).sortedBy { it.sendAt }

/**
 * When Echo next has something to do: a text to send, or one to own up to. Null when nothing is
 * waiting. A time in the past means now.
 */
internal fun List<ScheduledMessage>.nextWake(now: Long): Long? =
    filter { if (it.isHeld(now)) !it.told else true }.minOfOrNull { it.sendAt }
