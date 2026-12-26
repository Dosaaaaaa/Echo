package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The user's canned replies (e.g. "Can't talk right now"). Stored as an editable list in
 * the encrypted [SecureStore]. Nothing is ever sent automatically — a tap in a chat puts
 * one in the message box, and a tap on a notification, where there is no box, sends it.
 */
object QuickReplies {

    private const val KEY = "quick_replies_v1"
    private val json = Json { ignoreUnknownKeys = true }

    val DEFAULTS = listOf(
        "Can't talk right now",
        "I'll call you back",
        "On my way",
        "Running late, sorry",
        "Okay, thanks!"
    )

    private val _replies = MutableStateFlow(load())
    val replies: StateFlow<List<String>> = _replies.asStateFlow()

    private fun load(): List<String> {
        val raw = SecureStore.getString(KEY)
            ?: return DEFAULTS
        return runCatching { json.decodeFromString(ListSerializer(String.serializer()), raw) }
            .getOrDefault(DEFAULTS)
    }

    /** Re-reads from storage (call once after [SecureStore] is initialised). */
    fun refresh() { _replies.value = load() }

    /** The current list, even before any Compose collection. Safe for receivers. */
    fun current(): List<String> = _replies.value

    fun save(list: List<String>) {
        val cleaned = list.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        _replies.value = cleaned
        SecureStore.putString(KEY, json.encodeToString(ListSerializer(String.serializer()), cleaned))
    }

    fun add(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        save(_replies.value + t)
    }

    fun removeAt(index: Int) {
        val list = _replies.value.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            save(list)
        }
    }
}
