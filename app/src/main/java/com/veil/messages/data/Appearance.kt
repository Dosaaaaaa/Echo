package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How Echo looks, where that differs from the phone. Numbers and not enums, so that nothing here
 * depends on a name R8 may change, and a value from a newer build falls back to the default.
 */
@Serializable
data class Look(
    /** 0 follows the phone, 1 is always light, 2 always dark. */
    val theme: Int = 0,
    /** An index into [TEXT_SIZES]. On top of the phone's own font size, not instead of it. */
    val text: Int = 1
) {
    fun isDark(phoneIsDark: Boolean): Boolean = when (theme) { 1 -> false; 2 -> true; else -> phoneIsDark }

    val messageSp: Int get() = TEXT_SIZES.getOrElse(text) { TEXT_SIZES[1] }

    companion object { val TEXT_SIZES = listOf(14, 16, 19, 22) }
}

/** Read before anything is drawn, so it sits outside the passcode. Not in backups. */
object Appearance {

    private const val KEY = "appearance_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _look = MutableStateFlow(load())
    val look: StateFlow<Look> = _look.asStateFlow()

    fun refresh() { _look.value = load() }

    fun set(look: Look) {
        _look.value = look
        SecureStore.putString(KEY, json.encodeToString(Look.serializer(), look))
    }

    private fun load(): Look = SecureStore.getString(KEY)
        ?.let { runCatching { json.decodeFromString(Look.serializer(), it) }.getOrNull() } ?: Look()
}
