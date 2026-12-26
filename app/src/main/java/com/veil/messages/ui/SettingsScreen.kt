package com.veil.messages.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.veil.messages.data.MessageStore
import com.veil.messages.data.ContactStore
import com.veil.messages.data.Appearance
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.veil.messages.R
import com.veil.messages.data.AutoBackup
import com.veil.messages.data.Backup
import com.veil.messages.data.KeepFor
import com.veil.messages.data.QuickReplies
import com.veil.messages.data.Retention
import com.veil.messages.debug.DebugTools
import com.veil.messages.lock.LockState
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.MessageLineHeight
import com.veil.messages.ui.theme.Positive
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.util.BackupFolder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isDefaultSmsApp: Boolean,
    onSetDefaultSmsApp: () -> Unit,
    onImportExisting: () -> Unit,
    onManageContacts: () -> Unit,
    onChangePin: () -> Unit,
    onKeepFor: (KeepFor) -> Unit,
    onExportBackup: (passphrase: String) -> Unit,
    onAutoBackup: (passphrase: String) -> Unit,
    onBackUpNow: () -> Unit,
    onRestoreBackup: () -> Unit,
    onBack: () -> Unit
) {
    var askingPassphrase by remember { mutableStateOf(false) }
    var askingKeepFor by remember { mutableStateOf(false) }
    val retention by Retention.policy.collectAsState()
    val auto by AutoBackup.state.collectAsState()
    var askingAuto by remember { mutableStateOf(false) }
    var settingUpAuto by remember { mutableStateOf(false) }
    val settingsContext = LocalContext.current

    if (settingUpAuto) AutoBackupSetup(
        alreadyOn = auto.on,
        onDismiss = { settingUpAuto = false },
        onConfirm = { settingUpAuto = false; onAutoBackup(it) }
    ) else if (askingAuto) AutoBackupDialog(
        state = auto,
        onEvery = { askingAuto = false; AutoBackup.setEvery(settingsContext, it) },
        onNow = onBackUpNow,
        onPassphrase = { askingAuto = false; settingUpAuto = true },
        onOff = { askingAuto = false; AutoBackup.turnOff(settingsContext) },
        onDismiss = { askingAuto = false }
    )

    if (askingKeepFor) RetentionDialog(
        policy = retention,
        onSave = { askingKeepFor = false; onKeepFor(it ?: KeepFor.FOREVER) },
        onDismiss = { askingKeepFor = false }
    )

    GlassScaffold(
        topBar = {
            AppHeader(
                title = stringResource(R.string.settings_title),
                onBack = onBack,
                modifier = Modifier.barBackdrop()
            )
        }
    ) { padding ->
        Column(
            Modifier
                // Ends at the keyboard while it is up, and scrolls whatever is being typed in clear of
                // it. The box for a new quick reply used to be behind it.
                .imePadding()
                .verticalScroll(rememberScrollState())
                // Inside the scroll, so the page starts clear of the header and then runs
                // on under it — what contentPadding does for the lazy lists.
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // --- Privacy posture ------------------------------------------------
            SettingsGroup(caption = "Privacy") {
                InfoRow(
                    icon = Icons.Filled.Shield, iconTint = Positive,
                    title = stringResource(R.string.privacy_title),
                    body = stringResource(R.string.privacy_body)
                )
                RowDivider()
                InfoRow(
                    icon = Icons.Filled.CloudOff, iconTint = Accent,
                    title = stringResource(R.string.offline_title),
                    body = stringResource(R.string.offline_body)
                )
            }

            Spacer(Modifier.height(24.dp))

            // --- Messages -------------------------------------------------------
            SettingsGroup(caption = "Messages") {
                if (isDefaultSmsApp) {
                    InfoRow(
                        icon = Icons.Filled.CheckCircle, iconTint = Positive,
                        title = "Default SMS app",
                        body = "Echo is receiving your text messages."
                    )
                } else {
                    ActionRow(
                        icon = Icons.AutoMirrored.Filled.Message, iconTint = Accent,
                        title = "Set as default SMS app",
                        subtitle = "Recommended — many phones only deliver texts to the default app.",
                        onClick = onSetDefaultSmsApp
                    )
                }
                RowDivider()
                ActionRow(
                    icon = Icons.Filled.Download, iconTint = Accent,
                    title = "Import existing texts",
                    subtitle = "Copy the SMS history already on your phone. Duplicates are skipped.",
                    onClick = onImportExisting
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Filled.AutoDelete, iconTint = Accent,
                    title = stringResource(R.string.retention_title),
                    subtitle = keepForLabel(KeepFor.of(retention.everywhere)),
                    onClick = { askingKeepFor = true },
                    chevron = true
                )
                val held by MessageStore.conversations.collectAsState()
                val messages = held.sumOf { it.messages.size }
                if (messages > 0) {
                    RowDivider()
                    InfoRow(
                        icon = Icons.Filled.History, iconTint = Accent,
                        title = pluralStringResource(R.plurals.message_count, messages, messages),
                        body = stringResource(
                            R.string.stats_body,
                            pluralStringResource(R.plurals.spam_entry_threads, held.size, held.size),
                            Format.longDay(
                                held.minOf { c -> c.messages.minOfOrNull { it.timestamp } ?: Long.MAX_VALUE },
                                System.currentTimeMillis()
                            )
                        )
                    )
                }
            }

            Spacer(Modifier.height(24.dp))

            SettingsGroup(caption = stringResource(R.string.look_title)) { AppearanceSection() }

            Spacer(Modifier.height(24.dp))

            // --- Backup ---------------------------------------------------------
            // The counterweight to everything else in this screen. Because Echo keeps no
            // cloud copy and writes nothing to the system SMS provider, this file is the
            // only way a history survives a lost phone.
            SettingsGroup(caption = "Backup") {
                ActionRow(
                    icon = Icons.Filled.Schedule, iconTint = Accent,
                    title = stringResource(R.string.auto_backup_title),
                    subtitle = autoBackupSummary(auto),
                    onClick = {
                        if (BackupFolder.SUPPORTED) { if (auto.on) askingAuto = true else settingUpAuto = true }
                    },
                    chevron = BackupFolder.SUPPORTED
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Filled.Backup, iconTint = Accent,
                    title = "Export encrypted backup",
                    subtitle = stringResource(R.string.export_backup_body),
                    onClick = { askingPassphrase = true }
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Filled.Restore, iconTint = Accent,
                    title = "Restore from backup",
                    subtitle = "Merge a backup file into this phone. Nothing here is deleted — " +
                        "anything you already have is skipped.",
                    onClick = onRestoreBackup
                )
            }

            Spacer(Modifier.height(24.dp))

            // --- Contacts -------------------------------------------------------
            SettingsGroup(caption = "Contacts") {
                ActionRow(
                    icon = Icons.Filled.People, iconTint = Accent,
                    title = "Manage contacts",
                    subtitle = stringResource(
                        if (ContactStore.contacts.collectAsState().value.isEmpty()) R.string.contacts_none
                        else R.string.contacts_some
                    ),
                    onClick = onManageContacts,
                    chevron = true
                )
            }

            Spacer(Modifier.height(24.dp))

            // --- Quick replies --------------------------------------------------
            SettingsGroup(caption = "Quick replies") { QuickRepliesSection() }

            Spacer(Modifier.height(24.dp))

            // --- Security -------------------------------------------------------
            SettingsGroup(caption = "Security") {
                ActionRow(
                    icon = Icons.Filled.Lock, iconTint = Accent,
                    title = "Change passcode",
                    onClick = onChangePin,
                    chevron = true
                )
                RowDivider()
                AutoLockSection()
            }

            // --- Developer ------------------------------------------------------
            // Debug builds only. DebugTools.ENABLED is a per-build-type constant, so in a
            // release build this whole branch folds away and the seed code isn't compiled.
            if (DebugTools.ENABLED) {
                val context = LocalContext.current
                fun toast(message: String) {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }

                Spacer(Modifier.height(24.dp))

                SettingsGroup(caption = "Developer") {
                    ActionRow(
                        icon = Icons.Filled.BugReport, iconTint = SecondaryText,
                        title = "Seed demo data",
                        subtitle = "Fabricated threads covering codes, links, short codes and a long " +
                            "thread. Safe to run twice — duplicates are skipped.",
                        onClick = { toast(DebugTools.seed()) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.BugReport, iconTint = SecondaryText,
                        title = "Fake an incoming text",
                        subtitle = "Files and announces one inbound text, the way the radio would. " +
                            "Tap repeatedly: two ordinary texts, then one with a code, then a " +
                            "second sender.",
                        onClick = { toast(DebugTools.fakeIncoming(context)) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.BugReport, iconTint = SecondaryText,
                        title = "Fake texts arriving while locked",
                        subtitle = "Locks Echo, then lets four texts arrive into an archive with " +
                            "no key. They queue in the spool; the shade has to keep all four. " +
                            "Unlock and they should be in the inbox, unread and in order.",
                        onClick = { toast(DebugTools.fakeIncomingLocked(context)) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.BugReport, iconTint = SecondaryText,
                        title = "What's waiting to be filed",
                        subtitle = "How many queued arrivals the spool is holding, and whether " +
                            "the archive is open.",
                        onClick = { toast(DebugTools.spoolStatus()) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.BugReport, iconTint = SecondaryText,
                        title = "Fake a picture message",
                        subtitle = "Builds the push a picture message really arrives as and runs " +
                            "it through the same header parser.",
                        onClick = { toast(DebugTools.fakeMms(context)) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.BugReport, iconTint = SecondaryText,
                        title = "Replay send reports",
                        subtitle = "Walks the newest message you sent through Sent and then " +
                            "Delivered, using the same broadcasts the radio sends — without a radio.",
                        onClick = { toast(DebugTools.replayReports(context)) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.History, iconTint = DangerRed,
                        title = "Put the old store back",
                        subtitle = "Writes the archive back as one blob and removes the " +
                            "per-conversation records, so the next launch migrates for real. " +
                            "Force-stop Echo afterwards.",
                        onClick = { toast(DebugTools.demoteToOldStore()) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.History, iconTint = DangerRed,
                        title = "Take the passcode off the archive",
                        subtitle = "Puts the archive key back in the preferences the way it was " +
                            "before the passcode held it, and removes the passcode. Set one " +
                            "again and the re-wrap runs for real.",
                        onClick = { toast(DebugTools.demoteArchiveKey()) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.History, iconTint = DangerRed,
                        title = "Put the old preferences back",
                        subtitle = "Writes contacts, pins, drafts and the wrapped archive key " +
                            "back into the old encrypted preferences, so the next launch runs " +
                            "that migration for real. Force-stop Echo afterwards.",
                        onClick = { toast(DebugTools.demotePreferences(context)) }
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Filled.DeleteSweep, iconTint = DangerRed,
                        title = "Delete all messages",
                        subtitle = "Empties the message store so a migration can be re-run from " +
                            "clean. Contacts and your passcode are left alone.",
                        onClick = { toast(DebugTools.wipeMessages()) }
                    )
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    if (askingPassphrase) {
        BackupPassphraseDialog(
            onDismiss = { askingPassphrase = false },
            onConfirm = { passphrase ->
                askingPassphrase = false
                onExportBackup(passphrase)
            }
        )
    }
}

/**
 * Asks for the passphrase that will protect the backup file, and makes the stakes plain
 * before anything is written: this is a different secret from the app passcode, and nothing
 * anywhere can recover the file without it.
 *
 * The field is typed as a password, which also keeps the passphrase out of the keyboard's
 * personalised learning — the one route by which text can leave a phone this app has no
 * network permission to reach.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupPassphraseDialog(
    onDismiss: () -> Unit,
    title: String = stringResource(R.string.export_passphrase_title),
    intro: String? = null,
    confirm: String = stringResource(R.string.export_passphrase_go),
    dismiss: String = stringResource(R.string.action_cancel),
    onConfirm: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }

    val tooShort = passphrase.isNotEmpty() && passphrase.length < Backup.MIN_PASSPHRASE
    val mismatched = confirmation.isNotEmpty() && confirmation != passphrase
    val ready = passphrase.length >= Backup.MIN_PASSPHRASE && confirmation == passphrase

    AlertDialog(
        onDismissRequest = onDismiss,
        // A tap that misses would throw away a passphrase half typed.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (intro != null) {
                    Text(intro, fontSize = 14.sp, lineHeight = 19.sp)
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    "This is not your Echo passcode. A backup file can be copied and guessed " +
                        "at forever, so it needs a longer secret of its own — at least " +
                        "${Backup.MIN_PASSPHRASE} characters.",
                    fontSize = 13.sp, color = SecondaryText, lineHeight = 18.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Write it down somewhere safe. If you lose it, the file cannot be opened — " +
                        "not by you, and not by Echo.",
                    fontSize = 13.sp, color = DangerRed, lineHeight = 18.sp
                )
                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Passphrase") },
                    singleLine = true,
                    isError = tooShort,
                    supportingText = if (tooShort) {
                        { Text("At least ${Backup.MIN_PASSPHRASE} characters") }
                    } else null,
                    visualTransformation =
                        if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = confirmation,
                    onValueChange = { confirmation = it },
                    label = { Text("Type it again") },
                    singleLine = true,
                    isError = mismatched,
                    supportingText = if (mismatched) {
                        { Text("These don't match") }
                    } else null,
                    visualTransformation =
                        if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    // The keyboard covers the buttons, so its own key does the same.
                    keyboardActions = KeyboardActions(onDone = {
                        if (ready) onConfirm(passphrase) else defaultKeyboardAction(ImeAction.Done)
                    }),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    Modifier.fillMaxWidth().clickable { reveal = !reveal }.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = reveal, onCheckedChange = { reveal = it })
                    Text("Show passphrase", fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(passphrase) }, enabled = ready) {
                Text(confirm)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss) } }
    )
}

/** A tappable settings row: leading icon, title, optional subtitle and chevron. */
@Composable
private fun ActionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String? = null,
    chevron: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 13.sp, color = SecondaryText, lineHeight = 17.sp)
            }
        }
        if (chevron) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = SecondaryText.copy(alpha = 0.6f), modifier = Modifier.size(22.dp)
            )
        }
    }
}

/** A non-interactive settings row used for status / posture statements. */
@Composable
private fun InfoRow(icon: ImageVector, iconTint: Color, title: String, body: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(22.dp).padding(top = 1.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(body, fontSize = 13.sp, color = SecondaryText, lineHeight = 18.sp)
        }
    }
}

/** Hairline separator inset to align with row text, keeping grouped rows tidy. */
@Composable
private fun RowDivider() {
    HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 52.dp))
}

/** Editor for the canned replies offered in chats and on notifications. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickRepliesSection() {
    val replies by QuickReplies.replies.collectAsState()
    var newReply by rememberSaveable { mutableStateOf("") }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.quick_replies_body),
            fontSize = 13.sp, color = SecondaryText, lineHeight = 18.sp
        )
        Spacer(Modifier.height(12.dp))

        replies.forEachIndexed { index, text ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { QuickReplies.removeAt(index) }) {
                    Icon(Icons.Filled.Delete, "Delete reply", tint = SecondaryText)
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newReply,
                onValueChange = { newReply = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Add a quick reply") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done
                )
            )
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = {
                    if (newReply.isNotBlank()) { QuickReplies.add(newReply); newReply = "" }
                },
                enabled = newReply.isNotBlank()
            ) {
                Icon(
                    Icons.Filled.Add, "Add reply",
                    tint = if (newReply.isNotBlank()) Accent else SecondaryText
                )
            }
        }
    }
}

/** Light or dark, and how big messages are written. */
@Composable
private fun AppearanceSection() {
    val look by Appearance.look.collectAsState()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.look_theme), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Choices(
            listOf(R.string.look_theme_phone, R.string.look_theme_light, R.string.look_theme_dark), look.theme
        ) { Appearance.set(look.copy(theme = it)) }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.look_text), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Choices(
            listOf(R.string.look_text_small, R.string.look_text_normal, R.string.look_text_large, R.string.look_text_largest),
            look.text
        ) { Appearance.set(look.copy(text = it)) }
        Text(
            stringResource(R.string.look_text_sample), fontSize = look.messageSp.sp,
            lineHeight = MessageLineHeight, color = SecondaryText, modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(labels: List<Int>, chosen: Int, onChoose: (Int) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected = i == chosen, onClick = { onChoose(i) }, label = { Text(stringResource(label)) })
        }
    }

/** Lets the user choose how soon the locker re-engages after backgrounding. */
@Composable
private fun AutoLockSection() {
    val options = listOf(
        "Immediately" to 0L,
        "After 30 seconds" to 30_000L,
        "After 1 minute" to 60_000L
    )
    var selected by remember { mutableStateOf(LockState.getTimeoutMs()) }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Schedule, null, tint = Accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Auto-lock", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(
                    "How long Echo may stay open in the background before asking for your passcode.",
                    fontSize = 13.sp, color = SecondaryText, lineHeight = 17.sp
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        options.forEach { (label, ms) ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable { selected = ms; LockState.setTimeoutMs(ms) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = selected == ms, onClick = { selected = ms; LockState.setTimeoutMs(ms) })
                Spacer(Modifier.width(4.dp))
                Text(label, fontSize = 15.sp)
            }
        }
    }
}
