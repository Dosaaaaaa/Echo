package com.veil.vault

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.veil.vault.data.ContactStore
import com.veil.vault.data.SecureStore
import com.veil.vault.lock.LockState

class VaultApp : Application() {

    override fun onCreate() {
        super.onCreate()
        SecureStore.init(this)
        ContactStore.refresh()
        LockState.refreshSecurity()

        // Re-lock when the app leaves the foreground, honouring the auto-lock timeout,
        // and re-check on return in case the grace period elapsed while backgrounded.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = LockState.onBackground()
            override fun onStart(owner: LifecycleOwner) = LockState.lockIfTimedOut()
        })
    }
}
