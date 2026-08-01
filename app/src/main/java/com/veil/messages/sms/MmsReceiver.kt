package com.veil.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Required for Veil to be eligible as the system default SMS app. MMS handling is
 * not implemented (Veil is SMS-only and offline), so incoming MMS pushes are ignored.
 */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Intentionally no-op.
    }
}
