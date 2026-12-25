package com.veil.messages.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.AutoBackup
import com.veil.messages.data.AutoBackupState
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.util.BackupFolder

/** The units a schedule is typed in. */
internal enum class Every(val millis: Long, val label: Int, val plural: Int) {
    MINUTES(60_000L, R.string.every_minutes, R.plurals.every_minutes),
    HOURS(3_600_000L, R.string.every_hours, R.plurals.every_hours),
    DAYS(86_400_000L, R.string.every_days, R.plurals.every_days);

    companion object {
        /** The largest unit that says [every] exactly: 90 minutes, but 2 hours and not 120. */
        fun of(every: Long): Every = entries.last { every % it.millis == 0L || it == MINUTES }

        /** What was typed as a schedule, or null if it is not one Echo offers. */
        fun parse(amount: String, unit: Every): Long? = amount.trim().toLongOrNull()
            ?.takeIf { it in 1..100_000 }?.let { it * unit.millis }
            ?.takeIf { it in AutoBackup.SHORTEST..AutoBackup.LONGEST }
    }
}

@Composable
private fun everyLabel(every: Long): String {
    val unit = Every.of(every)
    val n = (every / unit.millis).toInt()
    return pluralStringResource(unit.plural, n, n)
}

/** The line under *Automatic backup* in Settings. */
@Composable
fun autoBackupSummary(state: AutoBackupState): String = when {
    !BackupFolder.SUPPORTED -> stringResource(R.string.auto_backup_unsupported)
    !state.on -> stringResource(R.string.auto_backup_off)
    state.failed -> stringResource(R.string.auto_backup_failed)
    state.writtenAt == 0L -> everyLabel(state.every)
    else -> stringResource(R.string.auto_backup_on, everyLabel(state.every), ago(state.checkedAt))
}

@Composable
private fun ago(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at in 0 until DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.just_now)
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

/** How often, where it is, and the three things to do about it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoBackupDialog(
    state: AutoBackupState,
    onEvery: (Long) -> Unit,
    onNow: () -> Unit,
    onPassphrase: () -> Unit,
    onOff: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var unit by remember { mutableStateOf(Every.of(state.every)) }
    var amount by remember { mutableStateOf((state.every / unit.millis).toString()) }
    val every = Every.parse(amount, unit)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.auto_backup_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.auto_backup_every)) },
                    singleLine = true,
                    isError = every == null,
                    supportingText = { Text(stringResource(R.string.auto_backup_range)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Every.entries.forEach {
                        FilterChip(
                            selected = unit == it, onClick = { unit = it }, label = { Text(stringResource(it.label)) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    if (state.writtenAt == 0L) stringResource(R.string.auto_backup_none_yet)
                    else stringResource(
                        R.string.auto_backup_where, BackupFolder.path(context), ago(state.writtenAt),
                        Formatter.formatShortFileSize(context, state.size)
                    ),
                    fontSize = 13.sp, color = SecondaryText, lineHeight = 18.sp
                )
                if (state.failed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.auto_backup_failed_more),
                        fontSize = 13.sp, color = DangerRed, lineHeight = 18.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.auto_backup_lost_phone),
                    fontSize = 13.sp, color = SecondaryText, lineHeight = 18.sp
                )
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onNow) { Text(stringResource(R.string.auto_backup_now)) }
                TextButton(onClick = onPassphrase) { Text(stringResource(R.string.auto_backup_passphrase)) }
                TextButton(onClick = onOff) {
                    Text(stringResource(R.string.auto_backup_turn_off), color = DangerRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { every?.let(onEvery) }, enabled = every != null) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** Choosing the passphrase, which is all that turning it on takes. */
@Composable
fun AutoBackupSetup(alreadyOn: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) = BackupPassphraseDialog(
    title = stringResource(if (alreadyOn) R.string.auto_backup_passphrase else R.string.auto_backup_offer_title),
    intro = if (alreadyOn) null
    else stringResource(R.string.auto_backup_offer_body, BackupFolder.path(LocalContext.current)),
    confirm = stringResource(if (alreadyOn) R.string.action_save else R.string.auto_backup_turn_on),
    dismiss = stringResource(if (alreadyOn) R.string.action_cancel else R.string.auto_backup_not_now),
    onDismiss = onDismiss,
    onConfirm = onConfirm
)

/** Asked once, of an Echo with nothing in it: this may be a reinstall with a backup waiting. */
@Composable
fun WelcomeBackDialog(onRestore: () -> Unit, onFresh: () -> Unit) {
    val folder = BackupFolder.path(LocalContext.current)
    AlertDialog(
        // Not dismissed by a stray tap: it is not asked again.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.welcome_back_title)) },
        text = { Text(stringResource(R.string.welcome_back_body, folder), lineHeight = 20.sp) },
        confirmButton = { TextButton(onClick = onRestore) { Text(stringResource(R.string.welcome_back_restore)) } },
        dismissButton = { TextButton(onClick = onFresh) { Text(stringResource(R.string.welcome_back_fresh)) } }
    )
}
