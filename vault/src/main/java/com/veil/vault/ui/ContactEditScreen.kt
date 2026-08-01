package com.veil.vault.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.vault.data.LabeledValue
import com.veil.vault.data.PrivateContact
import com.veil.vault.ui.theme.SecondaryText

private val PHONE_LABELS = listOf("Mobile", "Home", "Work", "Main", "Other")
private val EMAIL_LABELS = listOf("Personal", "Work", "Other")

@Composable
fun ContactEditScreen(
    initial: PrivateContact?,
    onBack: () -> Unit,
    onSave: (PrivateContact) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    val phones = remember {
        mutableStateListOf<LabeledValue>().apply {
            addAll(initial?.phones ?: emptyList())
            if (isEmpty()) add(LabeledValue("Mobile", ""))
        }
    }
    val emails = remember {
        mutableStateListOf<LabeledValue>().apply { addAll(initial?.emails ?: emptyList()) }
    }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var favorite by remember { mutableStateOf(initial?.favorite ?: false) }

    val canSave = name.isNotBlank() ||
        phones.any { it.value.isNotBlank() } || emails.any { it.value.isNotBlank() }

    fun buildAndSave() {
        onSave(
            PrivateContact(
                id = initial?.id ?: "",
                name = name,
                phones = phones.toList(),
                emails = emails.toList(),
                note = note,
                favorite = favorite
            )
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppHeader(
                title = if (initial == null) "New Contact" else "Edit Contact",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { buildAndSave() }, enabled = canSave) {
                        Text("Save", fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                .imePadding().padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(20.dp))

            // --- Phones --------------------------------------------------------
            FieldSection(title = "Phone") {
                phones.forEachIndexed { i, p ->
                    LabeledField(
                        labels = PHONE_LABELS,
                        item = p,
                        keyboard = KeyboardType.Phone,
                        onChange = { phones[i] = it },
                        onRemove = { phones.removeAt(i) }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                AddRow("Add phone") { phones.add(LabeledValue("Mobile", "")) }
            }

            Spacer(Modifier.height(20.dp))

            // --- Emails --------------------------------------------------------
            FieldSection(title = "Email") {
                emails.forEachIndexed { i, e ->
                    LabeledField(
                        labels = EMAIL_LABELS,
                        item = e,
                        keyboard = KeyboardType.Email,
                        onChange = { emails[i] = it },
                        onRemove = { emails.removeAt(i) }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                AddRow("Add email") { emails.add(LabeledValue("Personal", "")) }
            }

            Spacer(Modifier.height(20.dp))

            // --- Note ----------------------------------------------------------
            FieldSection(title = "Note") {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("Anything private worth remembering") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2, maxLines = 6
                )
            }

            Spacer(Modifier.height(20.dp))

            // --- Favorite ------------------------------------------------------
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Favorite", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text("Pin to the top of your contacts", fontSize = 13.sp, color = SecondaryText)
                }
                Switch(checked = favorite, onCheckedChange = { favorite = it })
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun FieldSection(title: String, content: @Composable () -> Unit) {
    Text(
        title.uppercase(),
        fontSize = 12.sp, letterSpacing = 0.6.sp, fontWeight = FontWeight.SemiBold,
        color = SecondaryText, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
    content()
}

@Composable
private fun LabeledField(
    labels: List<String>,
    item: LabeledValue,
    keyboard: KeyboardType,
    onChange: (LabeledValue) -> Unit,
    onRemove: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Tap the label chip to cycle through the preset labels — no dropdown needed.
        Box(
            Modifier
                .width(84.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable {
                    val idx = labels.indexOf(item.label).coerceAtLeast(0)
                    onChange(item.copy(label = labels[(idx + 1) % labels.size]))
                }
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(item.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(
            value = item.value,
            onValueChange = { onChange(item.copy(value = it)) },
            modifier = Modifier.weight(1f),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard)
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.RemoveCircleOutline, "Remove", tint = SecondaryText)
        }
    }
}

@Composable
private fun AddRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = MaterialTheme.colorScheme.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
