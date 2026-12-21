package com.veil.messages.util

import android.content.Context
import android.provider.BlockedNumberContract
import com.veil.messages.data.PhoneNumbers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone's own blocklist — the one the Phone app and Settings ▸ Blocked numbers keep — read
 * through [BlockedNumberContract]. The default SMS app may read it without any permission, so
 * the phone keeps one list: a number blocked there counts as blocked here too.
 *
 * **Read, never written.** The platform drops a text from a number on this list before any app
 * is handed it, so new texts from those numbers never reach Echo at all. What reading it buys is
 * the history: a thread from before the block moves to Spam with everything else from that
 * sender, and says why it went quiet. Echo's own blocks stay in [com.veil.messages.data.Blocklist]
 * — written here, they would make "goes to Spam" mean "is never seen".
 *
 * Held in memory only, since it is the phone's list rather than Echo's, and read again each
 * time Echo comes to the foreground, since another app can change it at any moment. Empty
 * whenever Echo is not the default SMS app — always, on the debug build, by design.
 */
object SystemBlocklist {

    private val _keys = MutableStateFlow<Set<String>>(emptySet())

    /** Normalised ([PhoneNumbers.key]) numbers on the phone's list. */
    val keys: StateFlow<Set<String>> = _keys.asStateFlow()

    /** Re-reads the phone's list. A content-provider query: call it off the main thread. */
    fun refresh(context: Context) {
        _keys.value = runCatching {
            // Not the default SMS app, or a user who may not block: the provider refuses, and
            // there is simply no phone list to honour.
            if (!BlockedNumberContract.canCurrentUserBlockNumbers(context)) return@runCatching emptySet()
            context.contentResolver.query(
                BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                arrayOf(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER),
                null, null, null
            )?.use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(0)?.let(PhoneNumbers::key).orEmpty()
                        if (key.isNotEmpty()) add(key)
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptySet())
    }
}
