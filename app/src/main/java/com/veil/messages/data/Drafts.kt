package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Unsent message text, kept per conversation so leaving a thread mid-sentence doesn't
 * throw the sentence away. Keyed on the conversation id ([MessageStore.conversationId]),
 * stored as encrypted JSON in [SecureStore] like everything else the user types —
 * a half-written message is every bit as private as a sent one.
 */
object Drafts {

    private const val KEY = "drafts_v1"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private val _drafts = MutableStateFlow(load())

    /** Conversation id → the text waiting in its composer. Threads with no draft are absent. */
    val drafts: StateFlow<Map<String, String>> = _drafts.asStateFlow()

    private fun load(): Map<String, String> {
        val raw = SecureStore.getString(KEY) ?: return emptyMap()
        return runCatching {
            json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), raw)
        }.getOrDefault(emptyMap())
    }

    /** Re-reads from storage (call once after [SecureStore] is initialised). */
    fun refresh() { _drafts.value = load() }

    fun get(conversationId: String): String = _drafts.value[conversationId].orEmpty()

    /** Saves (or, for blank text, removes) the draft for a thread. No-op if nothing changed. */
    fun set(conversationId: String, text: String) {
        synchronized(lock) {
            val current = _drafts.value
            val updated = current.toMutableMap()
            if (text.isBlank()) {
                if (updated.remove(conversationId) == null) return
            } else {
                if (current[conversationId] == text) return
                updated[conversationId] = text
            }
            persist(updated)
        }
    }

    /** Drops the draft for a thread — after sending it, or when the thread is deleted. */
    fun clear(conversationId: String) = set(conversationId, "")

    private fun persist(map: Map<String, String>) {
        _drafts.value = map
        SecureStore.putString(
            KEY,
            json.encodeToString(MapSerializer(String.serializer(), String.serializer()), map)
        )
    }
}

/**
 * Whether the text left in a thread's composer is kept when the thread closes.
 *
 * A draft belongs to a thread that still exists: delete a conversation with something
 * half-typed in it and the text must not come back as a draft in the inbox. But a thread
 * missing from [MessageStore] only means *deleted* while the archive is open. A locked archive
 * holds no threads at all ([MessageStore.onLocked]), so every thread looks deleted — and
 * locking is exactly what takes an open chat off the screen. That is how auto-lock threw away
 * whatever was being typed: on its default of *immediately*, stepping out to another app
 * mid-sentence was enough.
 *
 * Nothing can delete a thread while the archive is locked, so a locked archive always keeps
 * the text.
 *
 * Outside [Drafts] on purpose: the object reads [SecureStore] as it starts, and this has to run
 * in a JVM test.
 */
internal fun keepsDraft(archiveOpen: Boolean, threadExists: Boolean): Boolean =
    threadExists || !archiveOpen
