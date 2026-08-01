package com.veil.vault.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * A fully private, offline address book. Every contact is kept as encrypted JSON in
 * [SecureStore] (AES-256, hardware-backed key). There is no system-contacts access,
 * no permission, no sync — nothing ever leaves the device.
 */
object ContactStore {

    private const val KEY = "vault_contacts_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()

    private val _contacts = MutableStateFlow(load())
    val contacts: StateFlow<List<PrivateContact>> = _contacts.asStateFlow()

    private fun load(): List<PrivateContact> {
        val raw = SecureStore.getString(KEY) ?: return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(PrivateContact.serializer()), raw) }
            .getOrDefault(emptyList())
            .let(::sort)
    }

    /** Re-reads from storage. Call once after [SecureStore] is initialised. */
    fun refresh() { _contacts.value = load() }

    fun current(): List<PrivateContact> = _contacts.value

    fun get(id: String): PrivateContact? = _contacts.value.firstOrNull { it.id == id }

    private fun sort(list: List<PrivateContact>): List<PrivateContact> =
        list.sortedWith(
            compareBy(
                { it.displayName.firstOrNull()?.isLetterOrDigit() != true }, // symbols/blank last
                { it.displayName.lowercase() }
            )
        )

    private fun persist(list: List<PrivateContact>) {
        val sorted = sort(list)
        _contacts.value = sorted
        SecureStore.putString(KEY, json.encodeToString(ListSerializer(PrivateContact.serializer()), sorted))
    }

    /**
     * Creates or updates a contact. A blank [PrivateContact.id] means "new" and a
     * fresh id is minted. Empty phone/email fields are dropped before saving.
     * Returns the id of the stored contact.
     */
    fun save(draft: PrivateContact): String {
        synchronized(lock) {
            val clean = draft.copy(
                name = draft.name.trim(),
                phones = draft.phones.mapNotNull { it.cleanedOrNull() },
                emails = draft.emails.mapNotNull { it.cleanedOrNull() },
                note = draft.note.trim()
            )
            val list = _contacts.value.toMutableList()
            val idx = list.indexOfFirst { it.id == draft.id }
            return if (idx >= 0) {
                val kept = clean.copy(id = list[idx].id)
                list[idx] = kept
                persist(list)
                kept.id
            } else {
                val created = clean.copy(id = UUID.randomUUID().toString())
                persist(list + created)
                created.id
            }
        }
    }

    fun delete(id: String) {
        synchronized(lock) { persist(_contacts.value.filterNot { it.id == id }) }
    }

    fun toggleFavorite(id: String) {
        synchronized(lock) {
            persist(_contacts.value.map { if (it.id == id) it.copy(favorite = !it.favorite) else it })
        }
    }

    /** Removes every saved contact. The locker PIN is left intact. */
    fun deleteAll() {
        synchronized(lock) { persist(emptyList()) }
    }

    private fun LabeledValue.cleanedOrNull(): LabeledValue? {
        val v = value.trim()
        return if (v.isEmpty()) null else LabeledValue(label.trim().ifEmpty { "Other" }, v)
    }
}
