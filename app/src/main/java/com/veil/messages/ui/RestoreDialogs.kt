package com.veil.messages.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.AutoBackup
import com.veil.messages.data.BackupPayload
import com.veil.messages.util.BackupFolder
import com.veil.messages.data.Retention
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Positive
import com.veil.messages.ui.theme.SecondaryText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Asks for the passphrase that opens a chosen backup file.
 *
 * Only reached once the file has been confirmed to be a readable Echo backup — there is no
 * point making someone type a long secret to find out the file was the wrong one. A failed
 * attempt keeps the dialog open with [error] shown, rather than dropping the user back to
 * Settings to start the whole flow again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestorePassphraseDialog(
    error: String?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Open this backup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Enter the passphrase you chose when this backup was made. It is not your " +
                        "Echo passcode.",
                    fontSize = 13.sp, color = SecondaryText, lineHeight = 18.sp
                )
                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Passphrase") },
                    singleLine = true,
                    enabled = !busy,
                    isError = error != null,
                    supportingText = error?.let { { Text(it, color = DangerRed) } },
                    visualTransformation =
                        if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !busy) { reveal = !reveal }
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = reveal, onCheckedChange = { reveal = it }, enabled = !busy)
                    Text("Show passphrase", fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(passphrase) },
                enabled = passphrase.isNotEmpty() && !busy
            ) {
                Text(if (busy) "Opening…" else "Open")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        }
    )
}

/**
 * Shows what a backup actually holds, and what restoring it will and will not do, before
 * anything is written.
 *
 * This step exists because restoring is the one action in Echo that writes into an archive
 * with no undo behind it. Naming the date and the counts lets someone catch "that's the
 * wrong file" while it still costs nothing.
 */
@Composable
fun RestoreConfirmDialog(
    payload: BackupPayload,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val exported = remember(payload.exportedAt) {
        SimpleDateFormat("d MMMM yyyy, h:mm a", Locale.getDefault()).format(Date(payload.exportedAt))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore this backup?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DetailLine("Made", exported)
                DetailLine("Messages", payload.messageCount.toString())
                DetailLine("Contacts", payload.contacts.size.toString())
                if (payload.pinned.isNotEmpty()) {
                    DetailLine("Pinned threads", payload.pinned.size.toString())
                }
                if (payload.drafts.isNotEmpty()) {
                    DetailLine("Drafts", payload.drafts.size.toString())
                }
                if (payload.blocked.isNotEmpty()) {
                    DetailLine(stringResource(R.string.restore_detail_blocked), payload.blocked.size.toString())
                }
                if (payload.muted.isNotEmpty()) {
                    DetailLine(stringResource(R.string.restore_detail_muted), payload.muted.size.toString())
                }
                if (payload.archived.isNotEmpty()) {
                    DetailLine(stringResource(R.string.archive_title), payload.archived.size.toString())
                }
                DetailLine("Written by", "Echo ${payload.appVersion}")

                if (payload.unreadable > 0) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        pluralStringResource(R.plurals.restore_unreadable, payload.unreadable, payload.unreadable),
                        fontSize = 13.sp, color = DangerRed, lineHeight = 18.sp
                    )
                }
                if (payload.automaticEvery > 0 && !AutoBackup.state.value.on && BackupFolder.SUPPORTED) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.restore_continues), fontSize = 13.sp, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "Nothing on this phone is deleted. Anything you already have is skipped, " +
                        "and a reply you have half-typed is left alone.",
                    fontSize = 13.sp, color = Positive, lineHeight = 18.sp
                )
                if (Retention.policy.value.everywhere != 0) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.retention_restore_warning),
                        fontSize = 13.sp, color = DangerRed, lineHeight = 18.sp
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** One label-and-value row of the restore summary. */
@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 14.sp, color = SecondaryText, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
