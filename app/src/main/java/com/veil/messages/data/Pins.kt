package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Favourites, pinned to the top of the inbox and the address book. A pin is held against
 * the *normalised* number ([PhoneNumbers.key]) rather than a conversation or contact id, so
 * pinning someone in the address book also floats their thread — and a pin survives the
 * thread being deleted and started again. Stored as encrypted JSON in [SecureStore].
 */
object Pins {

    private const val KEY = "pinned_v1"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private val _pinned = MutableStateFlow(load())

    /** The pinned keys. Compare with [keyFor] — never with a raw address. */
    val pinned: StateFlow<Set<String>> = _pinned.asStateFlow()

    private fun load(): Set<String> {
        val raw = SecureStore.getString(KEY) ?: return emptySet()
        return runCatching { json.decodeFromString(ListSerializer(String.serializer()), raw) }
            .getOrDefault(emptyList())
            .toSet()
    }

    /** Re-reads from storage (call once after [SecureStore] is initialised). */
    fun refresh() { _pinned.value = load() }

    fun keyFor(address: String): String = PhoneNumbers.key(address)

    fun isPinned(address: String): Boolean = keyFor(address) in _pinned.value

    /** Pins or unpins [address]. Returns true if it is pinned afterwards. */
    fun toggle(address: String): Boolean {
        synchronized(lock) {
            val key = keyFor(address)
            if (key.isEmpty()) return false
            val updated = _pinned.value.toMutableSet()
            val nowPinned = updated.add(key)
            if (!nowPinned) updated.remove(key)
            persist(updated)
            return nowPinned
        }
    }

    /**
     * Adds [keys] to the pinned set, leaving existing pins alone. Used when restoring a
     * backup: [toggle] would be exactly wrong there, since a thread pinned on both the
     * backup and this phone would come back unpinned. Returns how many were new.
     *
     * [keys] are already-normalised [keyFor] values, which is what a backup stores.
     */
    fun merge(keys: Collection<String>): Int {
        synchronized(lock) {
            val updated = _pinned.value.toMutableSet()
            val before = updated.size
            updated.addAll(keys.filter { it.isNotEmpty() })
            val added = updated.size - before
            if (added > 0) persist(updated)
            return added
        }
    }

    private fun persist(set: Set<String>) {
        _pinned.value = set
        SecureStore.putString(KEY, json.encodeToString(ListSerializer(String.serializer()), set.toList()))
    }
}
