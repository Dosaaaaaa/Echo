package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A remembered set of keys: the shape [Pins] and [Blocklist] each wrote out for themselves, and
 * which [Muted] and [Archived] share. Stored in [SecureStore] as the same encrypted JSON list.
 *
 * These live beside the archive rather than inside it, and that is what makes them useful: a
 * text can arrive while Echo is locked, when no thread can be read, and whether it may make a
 * sound still has to be answered.
 */
abstract class KeySet internal constructor(private val storeKey: String) {

    private val lock = Any()
    private val _keys = MutableStateFlow(load())
    val keys: StateFlow<Set<String>> = _keys.asStateFlow()

    /** Re-reads from storage (call once after [SecureStore] is initialised). */
    fun refresh() { _keys.value = load() }

    /** Adds [added], leaving what is here alone. Returns how many were new. */
    fun merge(added: Collection<String>): Int = synchronized(lock) {
        val updated = _keys.value + added.filter { it.isNotEmpty() }
        val count = updated.size - _keys.value.size
        if (count > 0) persist(updated)
        count
    }

    protected fun remove(key: String): Boolean = synchronized(lock) {
        if (key !in _keys.value) return false
        persist(_keys.value - key)
        true
    }

    private fun load(): Set<String> = decodeKeys(SecureStore.getString(storeKey))

    private fun persist(updated: Set<String>) {
        _keys.value = updated
        SecureStore.putString(storeKey, encodeKeys(updated))
    }
}

/**
 * People whose texts arrive without a sound or a notification, and otherwise like anyone's:
 * in the inbox, unread, in their place. Held against [PhoneNumbers.key], as pins and blocks are.
 */
object Muted : KeySet("muted_v1") {

    fun isMuted(address: String): Boolean = PhoneNumbers.key(address) in keys.value

    fun mute(address: String) { merge(listOf(PhoneNumbers.key(address))) }

    fun unmute(address: String) { remove(PhoneNumbers.key(address)) }

    /** Whether a text from [address] may announce itself. A block silences, and so does a mute. */
    fun mayAnnounce(address: String): Boolean = !isMuted(address) && !Blocklist.isBlocked(address)
}

/**
 * Threads put away: out of the inbox, still searchable, nothing about them changed.
 *
 * Held against the conversation id rather than the number, because a local note can be put away
 * too and has no number. The id is built from [PhoneNumbers.key], so it is the same identity.
 *
 * **A thread comes back when something happens in it.** Putting one away means "done with this
 * for now", and a reply that landed where nobody looks would be a text lost with extra steps.
 * Muting is how to say the other thing, so a muted thread stays put away when its sender writes.
 */
object Archived : KeySet("archived_v1") {

    fun isArchived(conversationId: String): Boolean = conversationId in keys.value

    fun archive(conversationId: String) { merge(listOf(conversationId)) }

    fun unarchive(conversationId: String) { remove(conversationId) }

    /**
     * Called for every arrival, locked or not. A blocked sender's thread stays as it was, so
     * that unblocking still puts it back where it came from.
     */
    fun onIncoming(conversationId: String, address: String) {
        if (isArchived(conversationId) && Muted.mayAnnounce(address)) unarchive(conversationId)
    }
}
