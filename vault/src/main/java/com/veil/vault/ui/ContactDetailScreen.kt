package com.veil.vault.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.vault.data.LabeledValue
import com.veil.vault.data.PrivateContact
import com.veil.vault.lock.LockState
import com.veil.vault.ui.theme.DangerRed
import com.veil.vault.ui.theme.Divider
import com.veil.vault.ui.theme.SecondaryText

@Composable
fun ContactDetailScreen(
    contact: PrivateContact?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    if (contact == null) { onBack(); return }
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppHeader(
                title = "",
                onBack = onBack,
                actions = {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            if (contact.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            "Toggle favorite",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Filled.Edit, "Edit", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            // --- Identity ------------------------------------------------------
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(contact.displayName, size = 96)
                Spacer(Modifier.height(14.dp))
                Text(
                    contact.displayName,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (contact.favorite) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Favorite", fontSize = 13.sp, color = SecondaryText)
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            if (contact.phones.isNotEmpty()) {
                FieldCard {
                    contact.phones.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 16.dp))
                        ContactField(
                            label = p.label,
                            value = p.value,
                            primaryIcon = Icons.Filled.Call,
                            primaryDesc = "Call",
                            onPrimary = { dial(context, p.value) },
                            secondaryIcon = Icons.AutoMirrored.Filled.Message,
                            secondaryDesc = "Message",
                            onSecondary = { sms(context, p.value) },
                            onCopy = { copy(context, p.value, "Phone number copied") }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (contact.emails.isNotEmpty()) {
                FieldCard {
                    contact.emails.forEachIndexed { i, e ->
                        if (i > 0) HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 16.dp))
                        ContactField(
                            label = e.label,
                            value = e.value,
                            primaryIcon = Icons.Filled.Email,
                            primaryDesc = "Email",
                            onPrimary = { email(context, e.value) },
                            secondaryIcon = null,
                            secondaryDesc = null,
                            onSecondary = {},
                            onCopy = { copy(context, e.value, "Email copied") }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (contact.note.isNotBlank()) {
                FieldCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("NOTE", fontSize = 11.sp, letterSpacing = 0.6.sp, fontWeight = FontWeight.SemiBold, color = SecondaryText)
                        Spacer(Modifier.height(6.dp))
                        Text(contact.note, fontSize = 16.sp, lineHeight = 22.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Delete, null, tint = DangerRed, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Delete contact", color = DangerRed)
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete contact?") },
            text = { Text("This permanently removes ${contact.displayName} from your encrypted vault. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = DangerRed) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FieldCard(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        tonalElevation = 2.dp,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) { Column { content() } }
}

@Composable
private fun ContactField(
    label: String,
    value: String,
    primaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    primaryDesc: String,
    onPrimary: () -> Unit,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    secondaryDesc: String?,
    onSecondary: () -> Unit,
    onCopy: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label.uppercase(), fontSize = 11.sp, letterSpacing = 0.5.sp, fontWeight = FontWeight.SemiBold, color = SecondaryText)
            Spacer(Modifier.height(2.dp))
            Text(value, fontSize = 16.sp)
        }
        RoundAction(primaryIcon, primaryDesc, onPrimary)
        if (secondaryIcon != null) {
            Spacer(Modifier.width(4.dp))
            RoundAction(secondaryIcon, secondaryDesc ?: "", onSecondary)
        }
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onCopy) {
            Icon(Icons.Filled.ContentCopy, "Copy", tint = SecondaryText, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, desc, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
    }
}

// --- Handoffs (no INTERNET / no CALL_PHONE permission needed) -------------------

private fun launch(context: Context, intent: Intent, failMsg: String) {
    LockState.beginTrustedExcursion()
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, failMsg, Toast.LENGTH_SHORT).show() }
}

/** Opens the dialer pre-filled (ACTION_DIAL needs no permission and never auto-calls). */
private fun dial(context: Context, number: String) =
    launch(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")), "No dialer app available")

private fun sms(context: Context, number: String) =
    launch(context, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")), "No messaging app available")

private fun email(context: Context, address: String) =
    launch(context, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(address)}")), "No email app available")

private fun copy(context: Context, text: String, toast: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("contact", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}
