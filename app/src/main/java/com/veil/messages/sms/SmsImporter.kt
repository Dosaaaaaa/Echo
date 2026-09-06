package com.veil.messages.sms

import android.content.Context
import android.provider.Telephony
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
 */
object SmsImporter {

    suspend fun importExisting(context: Context): Int = withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        val cols = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE
        )
        val items = ArrayList<ImportItem>()
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI, cols, null, null,
                Telephony.Sms.DATE + " DESC"
            )?.use { c ->
                val iAddr = c.getColumnIndex(Telephony.Sms.ADDRESS)
                val iBody = c.getColumnIndex(Telephony.Sms.BODY)
                val iDate = c.getColumnIndex(Telephony.Sms.DATE)
                val iType = c.getColumnIndex(Telephony.Sms.TYPE)
                while (c.moveToNext()) {
                    val addr = c.getString(iAddr)?.takeIf { it.isNotBlank() } ?: continue
                    val body = c.getString(iBody) ?: continue
                    val date = if (iDate >= 0) c.getLong(iDate) else System.currentTimeMillis()
                    val type = if (iType >= 0) c.getInt(iType) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val incoming = type != Telephony.Sms.MESSAGE_TYPE_SENT
                    items.add(ImportItem(Channel.SMS, addr, body, date, incoming))
                }
            }
        }
        if (items.isEmpty()) 0 else MessageStore.importBatch(items)
    }
}
