package com.veil.messages.util

import android.content.Context
import android.content.Intent

/**
 * The companion address book. It is a separate app with a passcode and a store of its own, so
 * Echo can only open it, the way the launcher would: nothing is read from it or handed over.
 */
object VaultApp {
    private const val PACKAGE = "com.veil.vault"

    /** What opens Vault, or null when it isn't on this phone. */
    fun intent(context: Context): Intent? = context.packageManager.getLaunchIntentForPackage(PACKAGE)
}
