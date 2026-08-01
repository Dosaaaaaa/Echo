package com.veil.messages.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Required for Veil to be eligible as the system default SMS app. Handles the
 * "respond via message" action surfaced from the dialer; Veil does not implement
 * quick-reply, so this is a stub.
 */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
