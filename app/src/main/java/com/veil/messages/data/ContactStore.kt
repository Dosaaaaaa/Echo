package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/** A private, locally-stored contact. Never synced; lives only inside the encrypted store. */
@Serializable
data class Contact(
    val id: String,
    val name: String,
    val number: String
)

/**
 * A fully private, offline address book. Contacts are kept as encrypted JSON in
 * [SecureStore] (AES-256, hardware-backed key) — there is no system-contacts access,
 * no permission, no sync and nothing ever leaves the device. This deliberately replaces
 * the flaky system contact provider for name resolution and the compose picker.
 */
object ContactStore {

    private const val KEY = "contacts_book_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()

    private val _contacts = MutableStateFlow(load())
    val contacts: StateFlow<List<Contact>> = _contacts.asStateFlow()

    private fun load(): List<Contact> {
        val raw = SecureStore.getString(KEY) ?: return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(Contact.serializer()), raw) }
            .getOrDefault(emptyList())
            .sortedBy { it.name.lowercase() }
    }

    /** Re-reads from storage. Call once after [SecureStore] is initialised. */
    fun refresh() { _contacts.value = load() }

    fun current(): List<Contact> = _contacts.value

    private fun persist(list: List<Contact>) {
        val sorted = list.sortedBy { it.name.lowercase() }
        _contacts.value = sorted
        SecureStore.putString(KEY, json.encodeToString(ListSerializer(Contact.serializer()), sorted))
    }

    /** Adds a new contact, or updates the one with [id] if provided. Returns its id. */
    fun upsert(name: String, number: String, id: String? = null): String {
        synchronized(lock) {
            val cleanName = name.trim()
            val cleanNumber = number.trim()
            val list = _contacts.value.toMutableList()
            val existingIdx = id?.let { cid -> list.indexOfFirst { it.id == cid } } ?: -1
            return if (existingIdx >= 0) {
                val updated = list[existingIdx].copy(name = cleanName, number = cleanNumber)
                list[existingIdx] = updated
                persist(list)
                updated.id
            } else {
                val contact = Contact(UUID.randomUUID().toString(), cleanName, cleanNumber)
                persist(list + contact)
                contact.id
            }
        }
    }

    /**
     * Bulk-imports [entries] (name to number), skipping any whose number already matches a
     * saved contact or an earlier entry in the same batch. Persists once at the end.
     * Returns how many new contacts were added.
     */
    fun importMany(entries: List<Pair<String, String>>): Int {
        synchronized(lock) {
            val list = _contacts.value.toMutableList()
            val seen = list.map { normalize(it.number) }.toMutableSet()
            var added = 0
            for ((name, number) in entries) {
                val cleanNumber = number.trim()
                if (cleanNumber.isEmpty()) continue
                val key = normalize(cleanNumber)
                if (key.isNotEmpty() && !seen.add(key)) continue
                list.add(Contact(UUID.randomUUID().toString(), name.trim(), cleanNumber))
                added++
            }
            if (added > 0) persist(list)
            return added
        }
    }

    fun delete(id: String) {
        synchronized(lock) {
            persist(_contacts.value.filterNot { it.id == id })
        }
    }

    /** Returns the saved name for [number], matching across formatting differences, or null. */
    fun nameFor(number: String): String? {
        if (number.isBlank()) return null
        val target = normalize(number)
        if (target.isEmpty()) return null
        return _contacts.value.firstOrNull { numbersMatch(normalize(it.number), target) }
            ?.name?.takeIf { it.isNotBlank() }
    }

    /** Digits only, so "+1 (555) 123-4567" and "5551234567" compare equal. */
    private fun normalize(number: String): String = number.filter { it.isDigit() }

    /** Match on full equality or a shared 7+ digit suffix (handles country-code differences). */
    private fun numbersMatch(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val min = minOf(a.length, b.length)
        if (min < 7) return false
        return a.takeLast(min) == b.takeLast(min)
    }
}
