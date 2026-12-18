package com.veil.messages.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Required for Echo to be eligible as the default SMS app: the role is only offered to an app
 * that declares this service, behind `SEND_RESPOND_VIA_MESSAGE`. It is still a stub, and on a
 * current phone that costs less than it looks.
 *
 * Declining a call with a text does not come here. Telecom has sent that reply itself, through
 * `SmsManager`, since at least Android 9, so the caller gets the text whatever this does. What
 * does go missing is the record: a message sent by an app that is not the default lands in the
 * system SMS provider, which Echo only reads when it imports, so the thread never shows the
 * answer. That gap, and whether anything on a current phone still starts this service, is in
 * `PLAN.md`'s Parking lot.
 */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
