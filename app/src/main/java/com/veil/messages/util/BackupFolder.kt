package com.veil.messages.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import com.veil.messages.R
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Documents/Echo, where automatic backups go. Android 10 lets an app put files there without a
 * permission and keeps them when the app goes; before that it took storage access to the whole
 * phone, which Echo does not ask for.
 */
object BackupFolder {

    val SUPPORTED = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** As a person would look for it. The debug build has its own, being named differently. */
    fun path(context: Context): String =
        Environment.DIRECTORY_DOCUMENTS + "/" + context.getString(R.string.app_name)

    /**
     * The file picker, opened where the backups are. Left to itself it opens in Downloads, which
     * is empty, and tells someone who has just reinstalled Echo that there is nothing to restore.
     */
    class Pick : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input).putExtra(
                DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:" + path(context)
                )
            )
    }

    /** Writes a file and reads it back. Its address if every byte is there, or null and no file. */
    fun save(context: Context, bytes: ByteArray, at: Long): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) write(context, bytes, at) else null

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun write(context: Context, bytes: ByteArray, at: Long): String? {
        val resolver = context.contentResolver
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date(at))
        val uri = resolver.insert(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "Echo backup $stamp.echobak")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, path(context))
                // Out of sight until it is whole.
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        ) ?: return null
        val whole = runCatching {
            resolver.openFileDescriptor(uri, "w")!!.use { file ->
                FileOutputStream(file.fileDescriptor).use { it.write(bytes); it.flush(); it.fd.sync() }
            }
            resolver.openInputStream(uri)!!.use { it.readBytes() }.contentEquals(bytes) &&
                resolver.update(
                    uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null
                ) == 1
        }.getOrDefault(false)
        if (!whole) { delete(context, uri.toString()); return null }
        return uri.toString()
    }

    fun exists(context: Context, address: String): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(address), "r")!!.use { it.statSize > 0 }
    }.getOrDefault(false)

    /** True once it is gone, including when somebody else got there first. */
    fun delete(context: Context, address: String): Boolean = runCatching {
        context.contentResolver.delete(Uri.parse(address), null, null)
    }.isSuccess && !exists(context, address)
}
