package com.veil.vault.data

import kotlinx.serialization.Serializable

/** A labelled field — e.g. ("Mobile", "+1 555 …") or ("Work", "a@b.com"). */
@Serializable
data class LabeledValue(
    val label: String,
    val value: String
)

/**
 * A single contact in the private, encrypted address book. Stored only as
 * encrypted JSON inside [SecureStore] — never synced, never exported, never
 * written to the system contact provider.
 */
@Serializable
data class PrivateContact(
    val id: String,
    val name: String,
    val phones: List<LabeledValue> = emptyList(),
    val emails: List<LabeledValue> = emptyList(),
    val note: String = "",
    val favorite: Boolean = false
) {
    /** Uppercase leading letter/digit for avatars and section headers. */
    val initial: String
        get() = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase()
            ?: phones.firstOrNull()?.value?.firstOrNull { it.isDigit() }?.toString()
            ?: "#"

    val displayName: String
        get() = name.ifBlank { phones.firstOrNull()?.value ?: emails.firstOrNull()?.value ?: "No name" }

    /** The single best line to show under the name in a list row. */
    val secondaryLine: String
        get() = phones.firstOrNull()?.value ?: emails.firstOrNull()?.value ?: ""
}
