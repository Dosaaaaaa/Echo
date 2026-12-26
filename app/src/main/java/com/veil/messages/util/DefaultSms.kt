package com.veil.messages.util

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony

/** Helpers for checking / requesting the system "default SMS app" role. */
object DefaultSms {

    /**
     * Whether Echo is the app the phone hands its texts to.
     *
     * From Android 10 on this is asked of the role itself. `getDefaultSmsPackage`, when it is the
     * default app that asks, also looks for every permission Android expects a messaging app to
     * hold, and answers "nobody" if one is missing. Echo does not ask for RECEIVE_WAP_PUSH, so on
     * Android 15 it was the default app while Settings went on offering to make it so, on a row
     * that did nothing when tapped.
     */
    fun isDefault(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
        else context.packageName == Telephony.Sms.getDefaultSmsPackage(context)

    /**
     * Returns an Intent that asks the system to make Veil the default SMS app,
     * or null if it already is (or the role isn't available).
     */
    fun requestIntent(context: Context): Intent? {
        if (isDefault(context)) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS) && !rm.isRoleHeld(RoleManager.ROLE_SMS))
                rm.createRequestRoleIntent(RoleManager.ROLE_SMS)
            else null
        } else {
            @Suppress("DEPRECATION")
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        }
    }
}
