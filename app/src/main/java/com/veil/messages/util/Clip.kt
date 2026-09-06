package com.veil.messages.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Copying to the system clipboard, and taking it back afterwards.
 *
 * The clip is flagged sensitive so Android 13+ paints no preview of it in the clipboard
 * toast — a one-time passcode or a private message has no business being redrawn by another
 * surface. Echo confirms the copy itself instead.
 *
 * It is then cleared a minute later. A copied OTP otherwise sits in the clipboard
 * indefinitely, readable by whatever the user opens next, which rather undoes the care taken
 * over storing it encrypted in the first place.
 *
 * **The clear is best-effort, and the limit is worth being honest about.** From Android 10 the
 * clipboard can only be *read* by the app in the foreground. Writing is not restricted — the
 * "Copy 483920" button on a notification puts a code on the clipboard from a broadcast
 * receiver with Echo closed and the phone locked, and it works. But clearing has to read first,
 * to be sure the clip is still the one Echo put there rather than something the user copied
 * since, and that read returns nothing from the background. So if someone copies a code and
 * immediately switches to their banking app to paste it, Echo cannot reach the clipboard to
 * clear it — the attempt silently does nothing. What this does cover is the common case where
 * Echo is still open, or is returned to later: [clearIfDue] runs on the way back to the
 * foreground and clears anything whose minute elapsed while the app was away. Nothing here can
 * clear a clip while another app is in front.
 */
object Clip {

    /** How long a copied clip is allowed to linger. */
    private const val CLEAR_AFTER_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var pending: Job? = null

    /** The text Echo put on the clipboard, so a clip someone else set is never touched. */
    private var copied: String? = null
    private var clearAt = 0L

    fun copy(context: Context, label: String, text: String) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        manager.setPrimaryClip(clip)

        copied = text
        clearAt = SystemClock.elapsedRealtime() + CLEAR_AFTER_MS
        pending?.cancel()
        pending = scope.launch {
            delay(CLEAR_AFTER_MS)
            clearIfStillOurs(appContext)
        }
    }

    /**
     * Clears an expired clip if one is outstanding. Called when the app returns to the
     * foreground, which is the only moment a clip whose timer ran out while Echo was in the
     * background can actually be reached.
     */
    fun clearIfDue(context: Context) {
        if (copied != null && SystemClock.elapsedRealtime() >= clearAt) {
            clearIfStillOurs(context.applicationContext)
        }
    }

    /**
     * Removes the clip, but only if it is still the one Echo put there — the user may well
     * have copied something else since, and taking that away would be its own small betrayal.
     */
    private fun clearIfStillOurs(appContext: Context) {
        val ours = copied ?: return
        val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return

        // Returns null when Echo is not in the foreground, from Android 10 onwards. That is
        // the documented limit above, and it is why this is a no-op rather than a failure.
        val current = runCatching { manager.primaryClip } .getOrNull() ?: return
        val currentText = current.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        if (currentText != ours) {
            // Superseded by something the user copied since. Stop tracking it.
            copied = null
            return
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.clearPrimaryClip()
            } else {
                manager.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
        copied = null
    }
}
