package com.veil.messages.sms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.veil.messages.data.MessageStore
import com.veil.messages.data.Scheduled
import com.veil.messages.data.SecureStore
import com.veil.messages.data.nextWake
import com.veil.messages.util.Notifications

/**
 * Wakes Echo when a scheduled text is due, and sends it.
 *
 * **Two alarms, neither of them exact.** An exact one needs a permission, and nobody minds a
 * birthday wish at three minutes past. `setWindow` is good to about ten minutes but waits while
 * the phone is in deep sleep; `setAndAllowWhileIdle` goes off in deep sleep but may take up to an
 * hour over it. Whichever is first sends the text, and the other finds nothing to do.
 */
object Scheduler {

    private const val WINDOW = 10 * 60 * 1000L

    /** The least time before trying again, so a disk that refuses to write is not a tight loop. */
    private const val RETRY = 60 * 1000L

    /** Sets the alarms for whatever is next, or clears them. Cheap, and safe to repeat. */
    fun arm(context: Context, notBefore: Long = 0) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val next = Scheduled.messages.value.nextWake(System.currentTimeMillis())
        if (next == null) {
            alarms.cancel(alarm(app, 0))
            alarms.cancel(alarm(app, 1))
            return
        }
        val at = maxOf(next, notBefore)
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW, alarm(app, 0))
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(app, 1))
    }

    /** Sends what is due, and says so about anything that is not going to go by itself. */
    @Synchronized
    fun run(context: Context) {
        val now = System.currentTimeMillis()
        val waiting = Scheduled.messages.value
        waiting.filter { it.isDue(now) }.forEach { send(context, it.id, tellIfFailed = true) }

        val stuck = waiting.filter { it.isHeld(now) && !it.told }
        stuck.forEach { Notifications.notifyNotSent(context, it.address) }
        if (stuck.isNotEmpty()) Scheduled.markTold(stuck.map { it.id }.toSet())
        arm(context, notBefore = now + RETRY)
    }

    /**
     * Sends one now, whatever its time. From here on it is an ordinary message in the thread.
     * [tellIfFailed] is off when someone pressed Send now, and is watching the bubble.
     */
    @Synchronized
    fun send(context: Context, id: String, tellIfFailed: Boolean = false) {
        val message = Scheduled.claim(id) ?: return
        SmsSender.send(
            context, message.address, message.body, message.subscriptionId, tellIfFailed
        )
        Scheduled.remove(id)
    }

    private fun alarm(app: Context, which: Int): PendingIntent = PendingIntent.getBroadcast(
        app, which, Intent(app, ScheduledSendReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/**
 * The alarm going off, and the two moments that lose alarms: a restart, and Echo being updated.
 * All three want the same thing, which is to send what is due and set the next alarm.
 */
class ScheduledSendReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SecureStore.init(context)
        MessageStore.load()
        Scheduler.run(context)
    }
}
