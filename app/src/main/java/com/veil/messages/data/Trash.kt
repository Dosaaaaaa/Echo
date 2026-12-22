package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * One deletion: a whole thread, or the messages picked out of one.
 *
 * An act rather than a pile of messages, because the act is what gets undone. Someone who
 * deleted three messages and then the thread they came from has two things to change their
 * mind about.
 */
@Serializable
data class Deleted(
    val id: String,
    val deletedAt: Long,
    /** The thread as it stood, holding only the messages that went. */
    val conversation: Conversation,
    /** What was half-typed in the thread when it went, so that undoing brings it back too. */
    val draft: String = ""
)

/**
 * Recently deleted: what was deleted from the archive, kept for [KEEP_DAYS] days.
 *
 * Echo's copy of a text is usually the only copy there is — nothing is written to the phone's
 * SMS provider, and nothing is backed up unless someone asks. Deleting was final at the first
 * tap, on an archive like that.
 *
 * ## Where it lives
 *
 * A [RecordStore] of its own beside the archive, under the same key, so a deleted message is
 * behind the passcode exactly as it was before. Not *in* the archive: [MessageStore.readAll]
 * takes everything in that directory for a live thread, and a build that did not know better
 * would put the deleted ones back in the inbox.
 *
 * ## In what order
 *
 * The copy here is written before the archive lets go, and an undo is written to the archive
 * before the copy here goes. Being killed in between leaves the messages in both places, which
 * an undo folds back together; the other order would leave them in neither.
 *
 * ## What it is not
 *
 * It is not in backups. A backup is a file kept for years, and something deleted this morning
 * has no business in it. And it empties when Echo is next opened after the thirty days, not on
 * the hour: while Echo is locked there is no key to tell which of these is old enough.
 */
object Trash {

    const val KEEP_DAYS = 30
    private const val DAY = 24 * 60 * 60 * 1000L

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * Never held across a call into [MessageStore], which calls [advanceStatus] while holding
     * its own lock. Taking the two in both orders is how a delete and a delivery report would
     * stop each other for good.
     */
    private val lock = Any()

    private val _items = MutableStateFlow<List<Deleted>>(emptyList())

    /** Newest deletion first. Empty while the archive is locked, like everything behind it. */
    val items: StateFlow<List<Deleted>> = _items.asStateFlow()

    /** Reads what is here, dropping what has had its thirty days. Does nothing while locked. */
    fun load(now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (!SecureStore.trash.isOpen) return
            _items.value = readKept(SecureStore.trash, now)
        }
    }

    /** The counterpart of [MessageStore.onLocked]: nothing deleted stays in memory either. */
    fun onLocked() {
        synchronized(lock) { _items.value = emptyList() }
    }

    /**
     * Deletes [messageIds] from a thread, or the whole thread when that is null. Returns the
     * entry to hand to [restore], or null if nothing was deleted — because there was nothing
     * there, or because the copy could not be written, in which case the messages stay put.
     *
     * Only the messages copied here are removed. A text landing between the two steps is in
     * nobody's copy, and "the whole thread" would have taken it along.
     */
    fun delete(
        conversationId: String,
        messageIds: Set<String>? = null,
        now: Long = System.currentTimeMillis()
    ): Deleted? {
        val thread = MessageStore.conversation(conversationId) ?: return null
        val entry = entryFor(thread, messageIds, Drafts.get(conversationId), now) ?: return null
        synchronized(lock) {
            if (runCatching { write(SecureStore.trash, entry) }.isFailure) return null
            _items.value = listOf(entry) + _items.value
        }
        MessageStore.deleteMessages(conversationId, entry.conversation.messages.map { it.id }.toSet())
        return entry
    }

    /**
     * Puts a deletion back. False if the archive would not take it, and then it is still here.
     */
    fun restore(id: String): Boolean {
        val entry = _items.value.firstOrNull { it.id == id } ?: return false
        if (!MessageStore.putBack(entry.conversation)) return false
        // Something typed since is newer, and more likely to be wanted.
        val thread = entry.conversation.id
        if (entry.draft.isNotBlank() && Drafts.get(thread).isBlank()) Drafts.set(thread, entry.draft)
        discard(id)
        return true
    }

    /** Deletes one entry for good. */
    fun discard(id: String) {
        synchronized(lock) {
            if (runCatching { SecureStore.trash.delete(id) }.isFailure) return
            _items.value = _items.value.filterNot { it.id == id }
        }
    }

    /** Deletes everything here for good, along with anything in it that can no longer be read. */
    fun empty() {
        synchronized(lock) {
            SecureStore.trash.clear()
            _items.value = emptyList()
        }
    }

    /**
     * Records what the radio said about a message that was deleted before it answered.
     *
     * Deleting a text moments after sending it and then undoing that is the likeliest undo
     * there is, and the report usually lands in between. Dropped, the message would come back
     * saying "Sending…" and go on saying it.
     */
    fun advanceStatus(messageId: String, reported: MsgStatus) {
        synchronized(lock) {
            val entry = _items.value.firstOrNull { e -> e.conversation.messages.any { it.id == messageId } } ?: return
            val changed = entry.withStatus(messageId, reported)
            if (changed == entry) return
            _items.value = _items.value.map { if (it.id == entry.id) changed else it }
            runCatching { write(SecureStore.trash, changed) }
        }
    }

    // --- The parts that need no phone ---------------------------------------------------

    /** The entry deleting [messageIds] from [thread] would make, or null if it would take nothing. */
    internal fun entryFor(thread: Conversation, messageIds: Set<String>?, draft: String, now: Long): Deleted? {
        val going = thread.messages.filter { messageIds == null || it.id in messageIds }
        if (going.isEmpty()) return null
        val whole = going.size == thread.messages.size
        return Deleted(
            id = UUID.randomUUID().toString(),
            deletedAt = now,
            conversation = thread.copy(messages = going.toMutableList()),
            // A thread that is staying keeps its own draft.
            draft = if (whole) draft else ""
        )
    }

    internal fun Deleted.withStatus(messageId: String, reported: MsgStatus): Deleted = copy(
        conversation = conversation.copy(
            messages = conversation.messages.map {
                if (it.id == messageId) it.copy(status = MessageStore.nextStatus(it.status, reported)) else it
            }.toMutableList()
        )
    )

    /** Whole days until this goes, never less than one: it is still here, so it is not zero. */
    fun daysLeft(deletedAt: Long, now: Long = System.currentTimeMillis()): Int {
        val left = deletedAt + KEEP_DAYS * DAY - now
        return ((left + DAY - 1) / DAY).toInt().coerceIn(1, KEEP_DAYS)
    }

    internal fun write(records: RecordStore, entry: Deleted) =
        records.write(entry.id, json.encodeToString(Deleted.serializer(), entry).toByteArray(Charsets.UTF_8))

    /** Everything readable in [records] and not yet due, newest first. What is due is deleted. */
    internal fun readKept(records: RecordStore, now: Long): List<Deleted> {
        val (due, kept) = records.readAll().records.values
            .mapNotNull { bytes ->
                runCatching {
                    json.decodeFromString(Deleted.serializer(), bytes.toString(Charsets.UTF_8))
                }.getOrNull()
            }
            .partition { now - it.deletedAt >= KEEP_DAYS * DAY }
        due.forEach { runCatching { records.delete(it.id) } }
        return kept.sortedByDescending { it.deletedAt }
    }
}
