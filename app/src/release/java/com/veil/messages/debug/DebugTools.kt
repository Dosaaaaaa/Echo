package com.veil.messages.debug

import android.content.Context

/**
 * Release twin of the debug-only developer tools. Same shape, no behaviour — [ENABLED] is
 * false, so the Developer group in Settings is never composed and the seed code in
 * `src/debug` is not compiled into a release build at all.
 *
 * Keep the two in sync: anything added to the debug object needs a no-op here, or release
 * builds stop compiling.
 */
object DebugTools {

    const val ENABLED = false

    /** Release builds do import the phone's history — that is how a new install is populated. */
    const val IMPORTS_PHONE_SMS = true

    /** And they receive texts, whether or not they hold the SMS role. That is the app. */
    const val RECEIVES_LIVE_SMS = true

    /** And they keep every screen out of screenshots and the recent-apps preview. */
    const val BLOCKS_SCREENSHOTS = true

    fun seed(): String = ""

    fun replayReports(context: Context): String = ""

    fun fakeIncoming(context: Context): String = ""

    fun fakeIncomingLocked(context: Context): String = ""

    fun spoolStatus(): String = ""

    fun demoteArchiveKey(): String = ""

    fun fakeMms(context: Context): String = ""

    fun demoteToOldStore(): String = ""

    fun demotePreferences(context: Context): String = ""

    fun wipeMessages(): String = ""
}
