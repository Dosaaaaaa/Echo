package com.veil.messages.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.veil.messages.data.Channel
import com.veil.messages.data.ImportItem
import com.veil.messages.data.MessageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One-time import of the phone's existing SMS history into Veil's encrypted store.
 * Reads the system SMS provider (requires READ_SMS) and copies both received and
 * sent texts. Nothing leaves the device.
 *
 * **There is no longer a cap on how much it reads.** It used to stop at 2 000 messages,
 * which on the phone this is developed against would have quietly abandoned 6 375 of the
 * 8 375 texts in the provider — and left no record that it had, so the missing years looked
 * like they had simply never existed. The cap was there because both halves of an import
 * were expensive: the whole archive was re-encrypted as one blob, and every incoming message
 * was compared against every message already in its thread. Records fixed the first and a
 * fingerprint set fixed the second, so the honest thing is now also the affordable one.
 *
 * The permission is given back once an import has worked ([handBack]), so a failure has to be told
 * apart from a phone with nothing on it: [importExisting] answers null when it could not read the
 * texts or could not keep them, and only a number means the history is safely here.
 */
object SmsImporter {

    suspend fun importExisting(context: Context): Int? = withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        val cols = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.DATE_SENT,
            Telephony.Sms.TYPE
        )
        val items = ArrayList<ImportItem>()
        val read = runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI, cols, null, null,
                Telephony.Sms.DATE + " DESC"
            )?.use { c ->
                val iAddr = c.getColumnIndex(Telephony.Sms.ADDRESS)
                val iBody = c.getColumnIndex(Telephony.Sms.BODY)
                val iDate = c.getColumnIndex(Telephony.Sms.DATE)
                val iSent = c.getColumnIndex(Telephony.Sms.DATE_SENT)
                val iType = c.getColumnIndex(Telephony.Sms.TYPE)
                while (c.moveToNext()) {
                    val addr = c.getString(iAddr)?.takeIf { it.isNotBlank() } ?: continue
                    val body = c.getString(iBody) ?: continue
                    val date = if (iDate >= 0) c.getLong(iDate) else System.currentTimeMillis()
                    val type = if (iType >= 0) c.getInt(iType) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val incoming = type != Telephony.Sms.MESSAGE_TYPE_SENT
                    val sentAt = if (iSent >= 0) c.getLong(iSent) else 0
                    items.add(ImportItem(Channel.SMS, addr, body, date, incoming, sentAt = sentAt))
                }
            } != null
        }.getOrDefault(false)
        if (!read) return@withContext null
        val added = if (items.isEmpty()) 0 else MessageStore.importFromPhone(items)
        // Locked part-way: importFromPhone kept nothing, and 0 would read as "nothing new".
        added.takeIf { MessageStore.isOpen }
    }

    fun canRead(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /**
     * Gives READ_SMS back to the phone. Echo needs it for the import and for nothing else, and a
     * permission it does not hold is one nobody has to take its word about.
     *
     * Android takes it away once Echo has left the screen and its process is gone, and takes only
     * this one: receiving and sending are in the same group and stay, which was checked on
     * Android 15 with Echo as the default SMS app and without. If the permission came with that
     * role and not from a person, Android keeps it anyway, and no harm is done. Before Android 13 an app cannot do
     * this.
     */
    fun handBack(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canRead(context)) {
            context.revokeSelfPermissionOnKill(Manifest.permission.READ_SMS)
        }
    }
}
