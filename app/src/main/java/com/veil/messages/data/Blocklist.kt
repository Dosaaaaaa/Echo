package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Numbers whose texts go to Spam instead of the inbox, and arrive without a notification.
 *
 * Held against the normalised number ([PhoneNumbers.key]) — the identity threads and [Pins]
 * use — so blocking "+91 99000 12345" holds for "9900012345" too, and a block survives the
 * thread being deleted and the same person texting again. Stored as encrypted JSON in
 * [SecureStore], beside the pins.
 *
 * **A block files a text; it never throws one away.** A blocked number's messages are still
 * received and stored, and wait in Spam where they can be read. Nothing about a message changes
 * when its sender is blocked: Spam is not somewhere a thread is moved to, it is whichever
 * threads have a blocked sender right now ([Folders.of]), so unblocking puts a thread back
 * exactly as it was.
 *
 * That is also why these never go into the phone's own blocklist, which Echo only reads (see
 * `util/SystemBlocklist`). The platform drops a text from a number on that list before any app
 * is handed it, which would turn "goes to Spam" into "is never seen".
 */
object Blocklist {

    private const val KEY = "blocked_v1"
    private val lock = Any()

    private val _blocked = MutableStateFlow(load())

    /** The blocked keys. Compare with [PhoneNumbers.key] — never with a raw address. */
    val blocked: StateFlow<Set<String>> = _blocked.asStateFlow()

    /** Re-reads from storage (call once after [SecureStore] is initialised). */
    fun refresh() { _blocked.value = load() }

    fun isBlocked(address: String): Boolean = PhoneNumbers.key(address) in _blocked.value

    /** Blocks [address]. Returns false if it already was, or names no one. */
    fun block(address: String): Boolean = set(address, blocked = true)

    /** Unblocks [address]. Returns false if it was not blocked. */
    fun unblock(address: String): Boolean = set(address, blocked = false)

    /**
     * Adds [keys] to the blocklist, leaving everything already on it alone — a restore, which
     * merges and never clobbers. Returns how many were new. [keys] are already normalised,
     * which is what a backup stores.
     */
    fun merge(keys: Collection<String>): Int {
        synchronized(lock) {
            val updated = _blocked.value + keys.filter { it.isNotEmpty() }
            val added = updated.size - _blocked.value.size
            if (added > 0) persist(updated)
            return added
        }
    }

    private fun set(address: String, blocked: Boolean): Boolean {
        synchronized(lock) {
            val key = PhoneNumbers.key(address)
            if (key.isEmpty()) return false
            val current = _blocked.value
            val updated = if (blocked) current + key else current - key
            if (updated == current) return false
            persist(updated)
            return true
        }
    }

    private fun load(): Set<String> = decodeKeys(SecureStore.getString(KEY))

    private fun persist(keys: Set<String>) {
        _blocked.value = keys
        SecureStore.putString(KEY, encodeKeys(keys))
    }
}

private val keysJson = Json { ignoreUnknownKeys = true }

/**
 * The stored form: a JSON list of keys, the shape [Pins] has always used. Outside the object so
 * a test can check it without a [SecureStore], which needs a phone.
 *
 * Anything unreadable decodes as nobody blocked. That is the safe direction to fail in, because
 * a block only ever decides where a text is filed — never whether it is kept.
 */
internal fun decodeKeys(raw: String?): Set<String> {
    if (raw == null) return emptySet()
    return runCatching { keysJson.decodeFromString(ListSerializer(String.serializer()), raw) }
        .getOrDefault(emptyList())
        .filter { it.isNotEmpty() }
        .toSet()
}

internal fun encodeKeys(keys: Set<String>): String =
    keysJson.encodeToString(ListSerializer(String.serializer()), keys.sorted())
