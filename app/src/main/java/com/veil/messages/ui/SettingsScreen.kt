package com.veil.messages.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.veil.messages.data.QuickReplies
import com.veil.messages.debug.DebugTools
import com.veil.messages.lock.LockState
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.iMessageBlue
import com.veil.messages.ui.theme.iMessageGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isDefaultSmsApp: Boolean,
    onSetDefaultSmsApp: () -> Unit,
    onImportExisting: () -> Unit,
    onManageContacts: () -> Unit,
    onChangePin: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { AppHeader(title = "Settings", onBack = onBack) }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            // --- Privacy posture ------------------------------------------------
            SettingsGroup(caption = "Privacy") {
                InfoRow(
                    icon = Icons.Filled.Shield, iconTint = iMessageGreen,
                    title = "Private by design",
                    body = "Messages and your passcode are encrypted on this device " +
                        "(AES-256, hardware-backed). No Google services, no analytics, no cloud."
                )
                RowDivider()
                InfoRow(
                    icon = Icons.Filled.CloudOff, iconTint = iMessageBlue,
                    title = "Fully offline",
                    body = "This app has no INTERNET permission. Texts arrive over the cellular " +
                        "radio and never leave your phone."
                )
            }

            Spacer(Modifier.height(24.dp))

            // --- Messages -------------------------------------------------------
            SettingsGroup(caption = "Messages") {
                if (isDefaultSmsApp) {
                    InfoRow(
                        icon = Icons.Filled.CheckCircle, iconTint = iMessageGreen,
                        title = "Default SMS app",
                        body = "Echo is receiving your text messages."
                    )
                } else {
                    ActionRow(
                        icon = Icons.AutoMirrored.Filled.Message, iconTint = iMessageBlue,
                        title = "Set as default SMS app",
                        subtitle = "Recommended — many phones only deliver texts to the default app.",
                        onClick = onSetDefaultSmsApp
                    )
                }
                RowDivider()
                ActionRow(
                    icon = Icons.Filled.Download, iconTint = iMessageBlue,
                    title = "Import existing texts",
                    subtitle = "Copy the SMS history already on your phone. Duplicates are skipped.",
                    onClick = onImportExisting
                )
            }

            Spacer(Modifier.height(24.dp))

            // --- Contacts -------------------------------------------------------
            SettingsGroup(caption = "Contacts") {
                ActionRow(
                    icon = Icons.Filled.People, iconTint = iMessageBlue,
                    title = "Manage contacts",
                    subtitle = "A private address book, encrypted on this device. No system access, no sync.",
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
                    icon = Icons.Filled.Lock, iconTint = iMessageBlue,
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

/** Editor for the tap-to-send canned replies shown in chats and notifications. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickRepliesSection() {
    val replies by QuickReplies.replies.collectAsState()
    var newReply by remember { mutableStateOf("") }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            "One-tap canned messages for busy moments. They appear above the keyboard in a chat " +
                "and as buttons on incoming-message notifications. Nothing is ever sent automatically.",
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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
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
                    tint = if (newReply.isNotBlank()) iMessageBlue else SecondaryText
                )
            }
        }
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
            Icon(Icons.Filled.Schedule, null, tint = iMessageBlue, modifier = Modifier.size(22.dp))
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
