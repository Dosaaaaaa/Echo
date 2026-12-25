package com.veil.messages

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.veil.messages.data.Appearance
import com.veil.messages.data.Archived
import com.veil.messages.data.AutoBackup
import com.veil.messages.data.Blocklist
import com.veil.messages.data.ContactStore
import com.veil.messages.data.Drafts
import com.veil.messages.data.MessageStore
import com.veil.messages.data.Muted
import com.veil.messages.data.Pins
import com.veil.messages.data.QuickReplies
import com.veil.messages.data.Retention
import com.veil.messages.data.Scheduled
import com.veil.messages.data.SecureStore
import com.veil.messages.data.Trash
import com.veil.messages.lock.LockState
import com.veil.messages.sms.Scheduler
import com.veil.messages.util.BackupJob
import com.veil.messages.util.Clip
import com.veil.messages.util.Notifications
import com.veil.messages.util.SystemBlocklist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class VeilApp : Application() {

    override fun onCreate() {
        super.onCreate()
        SecureStore.init(this)
        MessageStore.load()
        Trash.load()
        QuickReplies.refresh()
        ContactStore.refresh()
        Pins.refresh()
        Blocklist.refresh()
        Muted.refresh()
        Archived.refresh()
        Retention.refresh()
        Drafts.refresh()
        Appearance.refresh()
        Scheduled.refresh()
        AutoBackup.refresh()
        LockState.refreshSecurity()
        Notifications.ensureChannel(this)
        // A force stop clears alarms and nothing announces it, so they are set on every start.
        Scheduler.arm(this)
        BackupJob.arm(this)

        // Re-lock when the app leaves the foreground, honouring the auto-lock timeout,
        // and re-check on return in case the grace period elapsed while backgrounded.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = LockState.onBackground()
            override fun onStart(owner: LifecycleOwner) {
                LockState.lockIfTimedOut()
                // From Android 10 only the foreground app may touch the clipboard, so a copy
                // whose minute ran out while Echo was away can only be cleared now.
                Clip.clearIfDue(this@VeilApp)
                // The phone's blocklist can change in the Phone app while Echo is away.
                owner.lifecycleScope.launch(Dispatchers.IO) { SystemBlocklist.refresh(this@VeilApp) }
                // One the phone slept through, or that a force stop cancelled.
                if (AutoBackup.state.value.isDue(System.currentTimeMillis()))
                    owner.lifecycleScope.launch(Dispatchers.IO) { AutoBackup.run(this@VeilApp) }
            }
        })
    }
}
