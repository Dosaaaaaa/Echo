package com.veil.vault.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.vault.data.ContactStore
import com.veil.vault.lock.LockState
import com.veil.vault.ui.theme.AccentBlue
import com.veil.vault.ui.theme.AccentGreen
import com.veil.vault.ui.theme.DangerRed
import com.veil.vault.ui.theme.Divider
import com.veil.vault.ui.theme.SecondaryText

@Composable
fun SettingsScreen(
    onChangePin: () -> Unit,
    onBack: () -> Unit
) {
    val contacts by ContactStore.contacts.collectAsState()
    var confirmWipe by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { AppHeader(title = "Settings", onBack = onBack) }
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            SettingsGroup(caption = "Privacy") {
                InfoRow(
                    Icons.Filled.Shield, AccentGreen, "Encrypted on device",
                    "Every contact is stored as AES-256 ciphertext with a hardware-backed key. No accounts, no analytics."
                )
                RowDivider()
                InfoRow(
                    Icons.Filled.CloudOff, AccentBlue, "No network, ever",
                    "Vault has no INTERNET permission and no access to your system contacts. Nothing can leave this device."
                )
                RowDivider()
                InfoRow(
                    Icons.Filled.VisibilityOff, AccentBlue, "Hidden from screenshots",
                    "The screen is marked secure, so contents are blocked from screenshots and the app switcher preview."
                )
            }

            Spacer(Modifier.height(24.dp))

            SettingsGroup(caption = "Security") {
                ActionRow(Icons.Filled.Lock, AccentBlue, "Change passcode", onClick = onChangePin, chevron = true)
                RowDivider()
                AutoLockSection()
            }

            Spacer(Modifier.height(24.dp))

            SettingsGroup(caption = "Data") {
                ActionRow(
                    Icons.Filled.DeleteForever, DangerRed,
                    "Delete all contacts",
                    subtitle = if (contacts.isEmpty()) "Your vault is already empty." else "Permanently wipe all ${contacts.size} saved contacts.",
                    titleColor = DangerRed,
                    onClick = { if (contacts.isNotEmpty()) confirmWipe = true }
                )
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Delete all contacts?") },
            text = { Text("This permanently erases every contact from your vault. Your passcode stays set. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { ContactStore.deleteAll(); confirmWipe = false }) {
                    Text("Delete all", color = DangerRed)
                }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String? = null,
    titleColor: Color = Color.Unspecified,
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
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = titleColor)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 13.sp, color = SecondaryText, lineHeight = 17.sp)
            }
        }
        if (chevron) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = SecondaryText.copy(alpha = 0.6f), modifier = Modifier.size(22.dp)
            )
        }
    }
}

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

@Composable
private fun RowDivider() {
    HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 52.dp))
}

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
            Icon(Icons.Filled.Schedule, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Auto-lock", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(
                    "How long Vault may stay open in the background before asking for your passcode.",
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
