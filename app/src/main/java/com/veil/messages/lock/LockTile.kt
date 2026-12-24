package com.veil.messages.lock

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.veil.messages.data.SecureStore

/**
 * Locks Echo from the quick settings, whatever auto-lock is set to: one pull and one tap, for
 * when someone is about to be handed the phone.
 *
 * It only ever locks. A tile that also opened Echo would be a way in that the lock screen of the
 * phone itself does not guard.
 */
class LockTile : TileService() {

    override fun onStartListening() = show()

    override fun onClick() {
        SecureStore.init(applicationContext)
        if (LockState.hasPin()) LockState.lock()
        show()
    }

    /** Lit while there is something to lock. */
    private fun show() {
        SecureStore.init(applicationContext)
        qsTile?.apply {
            state = when {
                !LockState.hasPin() -> Tile.STATE_UNAVAILABLE
                LockState.locked.value -> Tile.STATE_INACTIVE
                else -> Tile.STATE_ACTIVE
            }
            updateTile()
        }
    }
}
