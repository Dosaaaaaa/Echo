package com.veil.messages.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.veil.messages.data.ContactStore
import java.util.concurrent.ConcurrentHashMap

/** Best-effort contact-name resolution for phone numbers. Read-only, fully local. */
object Contacts {

    private val cache = ConcurrentHashMap<String, String>()

    /** Outcome of resolving a number from the contact picker, so the UI can report failures. */
    sealed interface PickResult {
        /** A picked number, plus the contact's display name when the picker exposed one. */
        data class Success(val number: String, val name: String? = null) : PickResult
        data class Failure(val reason: String) : PickResult
    }

    /** One name+number entry read from the phone's system address book. */
    data class SystemContact(val name: String, val number: String)

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Reads every phone number (with its display name) from the system contacts, in one pass.
     * Read-only and fully local — used by the in-app bulk importer so the user can select-all and
     * copy contacts into the private encrypted book *without* leaving the app (which would trip the
     * locker). Returns an empty list if permission is missing. Sorted by name, de-duplicated by number.
     */
    fun readAllSystemContacts(context: Context): List<SystemContact> {
        if (!hasPermission(context)) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<SystemContact>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )?.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext()) {
                    val number = numIdx.takeIf { it >= 0 }?.let { c.getString(it) }?.trim().orEmpty()
                    if (number.isEmpty()) continue
                    val key = number.filter { it.isDigit() }.ifEmpty { number }
                    if (!seen.add(key)) continue
                    val name = nameIdx.takeIf { it >= 0 }?.let { c.getString(it) }?.trim().orEmpty()
                    out.add(SystemContact(name.ifBlank { number }, number))
                }
            }
        }
        return out
    }

    /**
     * Returns a display name for [number], or [number] itself if unknown. The private
     * encrypted address book ([ContactStore]) wins first — no permission required — then
     * the system contacts (only if granted), then the raw number.
     */
    fun nameFor(context: Context, number: String): String {
        if (number.isBlank()) return number
        ContactStore.nameFor(number)?.let { return it }
        cache[number]?.let { return it }
        if (!hasPermission(context)) return number
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)
        )
        val name = runCatching {
            context.contentResolver.query(
                uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        val resolved = name?.takeIf { it.isNotBlank() } ?: number
        cache[number] = resolved
        return resolved
    }

    /**
     * Extracts a phone number from a Uri returned by the contact picker, reporting *why*
     * it failed instead of silently returning nothing. The common silent failure was a
     * missing READ_CONTACTS grant (the picked row can't be read back), now surfaced as a
     * clear [PickResult.Failure] the UI can show.
     */
    fun numberFromPickerUri(context: Context, uri: Uri): PickResult {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return PickResult.Failure("That contact entry was empty.")
                // The picker exposes the contact's display name on most rows — grab it if present.
                val nameIdx = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                val pickedName = if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotBlank() } else null
                // Case 1: ACTION_PICK on Phone.CONTENT_URI returns a data row with NUMBER.
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (numIdx >= 0) {
                    val n = c.getString(numIdx)
                    if (!n.isNullOrBlank()) return PickResult.Success(n, pickedName)
                }
                // Case 2: a contact Uri — resolve its first phone number by contact id.
                val idIdx = c.getColumnIndex(ContactsContract.Contacts._ID)
                if (idIdx >= 0) {
                    val resolved = phoneForContactId(context, c.getString(idIdx))
                    return if (!resolved.isNullOrBlank()) PickResult.Success(resolved, pickedName)
                    else PickResult.Failure("That contact has no phone number saved.")
                }
                PickResult.Failure("Couldn't read a number from that contact.")
            } ?: PickResult.Failure("Couldn't open the selected contact.")
        } catch (e: SecurityException) {
            PickResult.Failure("Contacts permission is needed to read the number.")
        } catch (e: Exception) {
            PickResult.Failure("Couldn't read that contact: ${e.message ?: "unknown error"}")
        }
    }

    private fun phoneForContactId(context: Context, contactId: String?): String? {
        if (contactId == null || !hasPermission(context)) return null
        return runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                arrayOf(contactId), null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }

    fun clearCache() = cache.clear()
}
