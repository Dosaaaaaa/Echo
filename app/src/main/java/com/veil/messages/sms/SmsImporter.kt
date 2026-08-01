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
 */
object SmsImporter {

    suspend fun importExisting(context: Context, limit: Int = 2000): Int = withContext(Dispatchers.IO) {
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
                while (c.moveToNext() && items.size < limit) {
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
