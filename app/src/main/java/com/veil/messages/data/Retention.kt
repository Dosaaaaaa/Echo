package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How long messages are kept before they are deleted on their own. [days] is what is stored. */
enum class KeepFor(val days: Int) {
    FOREVER(0), MONTH(30), YEAR(365);

    companion object {
        /** Anything unrecognised keeps everything. A number misread must not delete a history. */
        fun of(days: Int): KeepFor = entries.firstOrNull { it.days == days } ?: FOREVER
    }
}

/** The choice for everything, and the threads that have one of their own, by conversation id. */
@Serializable
data class RetentionPolicy(val everywhere: Int = 0, val threads: Map<String, Int> = emptyMap()) {

    fun forThread(conversationId: String): KeepFor = KeepFor.of(threads[conversationId] ?: everywhere)

    /** The thread's own choice, or null if it goes along with everything else. */
    fun ownChoice(conversationId: String): KeepFor? = threads[conversationId]?.let(KeepFor::of)

    fun withEverywhere(keep: KeepFor): RetentionPolicy = copy(everywhere = keep.days)

    fun withThread(conversationId: String, keep: KeepFor?): RetentionPolicy =
        copy(threads = if (keep == null) threads - conversationId else threads + (conversationId to keep.days))

    /** The messages old enough to go, by conversation id. Threads with none are left out. */
    fun due(
        conversations: List<Conversation>,
        pinned: Set<String>,
        drafts: Map<String, String>,
        now: Long
    ): Map<String, Set<String>> = buildMap {
        for (thread in conversations) {
            val keep = forThread(thread.id)
            if (keep == KeepFor.FOREVER) continue
            if (PhoneNumbers.key(thread.title) in pinned || !drafts[thread.id].isNullOrBlank()) continue
            val old = thread.messages
                .filter { now - it.timestamp >= keep.days * DAY && !(it.incoming && !it.read) && !it.starred }
                .map { it.id }.toSet()
            if (old.isNotEmpty()) put(thread.id, old)
        }
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun decode(raw: String?): RetentionPolicy =
            raw?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: RetentionPolicy()
    }
}

/**
 * Deleting old messages without being asked each time. Off until someone turns it on.
 *
 * The surest way to keep a message private is not to have it. But Echo's copy is usually the
 * only one, so this is the one place in the app that deletes without a tap, and it is built to
 * err towards keeping:
 *
 *  - What it takes goes to [Trash] first, like any other deletion, for [Trash.KEEP_DAYS] days.
 *  - Pinned threads are left alone, and so is one with a reply half-typed or waiting to go.
 *  - A starred message is one somebody asked to keep.
 *  - **A text nobody has read is never old enough.** Its date comes from the sender's network,
 *    and one that arrives stamped 1970 would otherwise be gone before it was seen.
 *  - A setting that cannot be read means keep everything.
 *
 * The choice is not in backups. A restore brings back exactly the old messages this would
 * take, and on a new phone nobody has asked for that.
 *
 * It runs while Echo is open and unlocked, because a locked Echo cannot read a date.
 */
object Retention {

    private const val KEY = "retention_v1"
    private val lock = Any()

    private val _policy = MutableStateFlow(load())
    val policy: StateFlow<RetentionPolicy> = _policy.asStateFlow()

    /** Re-reads from storage (call once after [SecureStore] is initialised). */
    fun refresh() { _policy.value = load() }

    fun setEverywhere(keep: KeepFor) = update { it.withEverywhere(keep) }

    fun setThread(conversationId: String, keep: KeepFor?) = update { it.withThread(conversationId, keep) }

    /**
     * Deletes what is due, and says how many messages went. [skip] is the threads on screen,
     * which should not lose messages while someone is looking at them. Call off the main thread.
     */
    fun sweep(skip: Set<String> = emptySet(), now: Long = System.currentTimeMillis()): Int =
        dueNow(_policy.value, now)
            .filterKeys { it !in skip }
            .entries.sumOf { (id, messages) -> Trash.delete(id, messages, now)?.conversation?.messages?.size ?: 0 }

    /** What [policy] would delete from the archive as it stands. */
    fun dueNow(policy: RetentionPolicy, now: Long = System.currentTimeMillis()): Map<String, Set<String>> =
        policy.due(
            MessageStore.conversations.value, Pins.pinned.value,
            // A text waiting to go counts as a draft: it is still being said.
            Drafts.drafts.value + Scheduled.messages.value.associate { it.conversationId to it.body },
            now
        )

    /**
     * Keeps a thread for good if the policy would take back what was just put back into it.
     * Returns true if it had to. Without this, putting an old conversation back would last
     * until Echo was next opened.
     */
    fun keepAfterRestore(conversationId: String): Boolean {
        if (conversationId !in dueNow(_policy.value)) return false
        setThread(conversationId, KeepFor.FOREVER)
        return true
    }

    private fun load(): RetentionPolicy = RetentionPolicy.decode(SecureStore.getString(KEY))

    private fun update(change: (RetentionPolicy) -> RetentionPolicy) {
        synchronized(lock) {
            _policy.value = change(_policy.value)
            SecureStore.putString(KEY, _policy.value.encode())
        }
    }
}
