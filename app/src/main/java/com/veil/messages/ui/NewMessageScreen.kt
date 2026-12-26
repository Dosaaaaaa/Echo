package com.veil.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.data.ContactStore
import com.veil.messages.data.PhoneNumbers
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.OnAvatar
import com.veil.messages.ui.theme.Positive
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.avatarFill

/**
 * What has been typed into a New Message screen: the recipients committed as chips, the number
 * still being typed into *To*, and the message.
 *
 * It lives outside the screen, with whoever opened it, because the screen does not last as long
 * as the message does. Locking takes every screen off the display — the lock gate composes the
 * passcode screen in their place — and anything a screen only `remember`s goes with it, so a
 * message being written when Echo locked came back to an empty screen. A thread's composer had
 * the same loss and keeps its text in [com.veil.messages.data.Drafts]; a message with no thread
 * yet has nowhere there to go, so `MainActivity` keeps this on the back-stack entry, which the
 * lock leaves alone.
 *
 * Like a thread's draft, it sits outside the passcode, held in memory while Echo is locked.
 * Unlike one, it is not on disk: if the system kills Echo in the background, it goes with the
 * back stack it lives on.
 */
@Stable
class NewMessageDraft(initialNumbers: List<String> = emptyList(), private val initialBody: String? = null) {
    val recipients: SnapshotStateList<String> = mutableStateListOf<String>().apply {
        addAll(chips(initialNumbers))
    }
    val number: MutableState<String> = mutableStateOf("")
    val body: MutableState<String> = mutableStateOf(initialBody.orEmpty())

    /**
     * Whether this is the message a link to [numbers] saying [linkBody] asks for, however much has
     * been written in it since. Only while it is still to those people and nobody else: a link to one
     * person must never land on a message that has since been turned to another.
     */
    fun answers(numbers: List<String>, linkBody: String?): Boolean =
        recipients.map { PhoneNumbers.key(it) } == chips(numbers).map { PhoneNumbers.key(it) } &&
            number.value.isBlank() && initialBody.orEmpty() == linkBody.orEmpty()

    private fun chips(numbers: List<String>) = numbers.map { it.trim() }.filter { it.isNotBlank() }.distinct()
}

/**
 * Compose a brand-new text to one or more recipients — type a number directly or pick from
 * your private contacts on a dedicated full-screen chooser — then fire it off to everyone at once.
 * Everything typed here is written into [draft], which the caller owns.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewMessageScreen(
    draft: NewMessageDraft,
    onBack: () -> Unit,
    onSend: (addresses: List<String>, body: String) -> Unit
) {
    // Confirmed recipients (chips). Manual typing lives in [number] until it's committed.
    val recipients = draft.recipients
    var number by draft.number
    var body by draft.body
    var showPicker by remember { mutableStateOf(false) }

    // Everything the message will actually go to: committed chips plus whatever is still
    // being typed, de-duplicated so a number can't be texted twice.
    val effective = (recipients + number.trim()).filter { it.isNotBlank() }.distinct()

    fun commitTyped() {
        val n = number.trim()
        if (n.isNotBlank() && n !in recipients) recipients.add(n)
        number = ""
    }

    // The contacts chooser is a whole screen of its own, not a cramped dialog.
    if (showPicker) {
        ContactPickerScreen(
            preselected = recipients.toList(),
            onBack = { showPicker = false },
            onDone = { picked ->
                recipients.clear()
                recipients.addAll(picked)
                showPicker = false
            }
        )
        return
    }

    GlassScaffold(
        topBar = { AppHeader(title = "New Message", onBack = onBack) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {

            // --- Recipient card ------------------------------------------------
            Box(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp))) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("To", color = SecondaryText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        TextField(
                            value = number,
                            onValueChange = { number = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Phone number", color = SecondaryText) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                onDone = { commitTyped() }
                            ),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent
                            )
                        )
                        if (number.isNotBlank()) {
                            IconButton(onClick = { commitTyped() }) {
                                Icon(Icons.Filled.Add, "Add this number", tint = Accent)
                            }
                        }
                        IconButton(onClick = { showPicker = true }) {
                            Icon(Icons.Filled.Contacts, "Pick from your contacts", tint = Accent)
                        }
                    }

                    // Committed recipients, shown as removable chips that wrap onto new lines.
                    if (recipients.isNotEmpty()) {
                        FlowRow(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recipients.forEach { r ->
                                RecipientChip(number = r, onRemove = { recipients.remove(r) })
                            }
                        }
                    }
                }
            }

            // --- Live recipient preview / empty hint ---------------------------
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    effective.size == 1 -> RecipientPreview(effective.first())
                    effective.size > 1 -> MultiRecipientPreview(effective)
                    else -> EmptyHint()
                }
            }

            // --- Composer ------------------------------------------------------
            Row(
                Modifier.navigationBarsPadding().imePadding().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextField(
                    value = body,
                    onValueChange = { body = it },
                    modifier = Modifier.weight(1f).fieldEdge(RoundedCornerShape(22.dp)),
                    placeholder = { Text("Text Message", color = SecondaryText) },
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = FieldContainer,
                        unfocusedContainerColor = FieldContainer,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent
                    )
                )
                Spacer(Modifier.width(8.dp))
                SendButton(
                    enabled = effective.isNotEmpty() && body.isNotBlank(),
                    onSend = { onSend(effective, body.trim()) }
                )
            }
        }
    }
}

/** A removable pill for one chosen recipient — shows the saved contact name when we know it. */
@Composable
private fun RecipientChip(number: String, onRemove: () -> Unit) {
    val label = rememberDisplayName(number)
    Surface(
        color = Accent.copy(alpha = 0.07f),
        shape = CircleShape
    ) {
        Row(
            Modifier.padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp)
            )
            // The whole end of the chip removes it. The cross alone was a 20 dp target.
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable { onRemove() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Close, "Remove", tint = Accent, modifier = Modifier.size(15.dp))
            }
        }
    }
}

/** A living preview of who the message will go to: avatar, resolved name, and a privacy note. */
@Composable
private fun RecipientPreview(number: String) {
    val name = rememberDisplayName(number)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(88.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(avatarFill(name)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                color = OnAvatar, fontSize = 34.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            name,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (name != number) {
            Spacer(Modifier.height(2.dp))
            Text(number, fontSize = 14.sp, color = SecondaryText)
        }
        Spacer(Modifier.height(14.dp))
        PrivacyFootnote()
    }
}

/** When several people are chosen, preview the group as a count plus the resolved names. */
@Composable
private fun MultiRecipientPreview(numbers: List<String>) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 24.dp)
    ) {
        Box(
            Modifier.size(88.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(avatarFill("group ${numbers.size}")),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Group, null, tint = OnAvatar, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("${numbers.size} recipients", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            numbers.joinToString(", ") { ContactStore.nameFor(it) ?: it },
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center,
            maxLines = 3, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "Each person gets their own private thread.",
            fontSize = 12.sp, color = SecondaryText, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        PrivacyFootnote()
    }
}

@Composable
private fun PrivacyFootnote() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Lock, null, tint = Positive, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text("SMS · stored encrypted on this device", fontSize = 12.sp, color = SecondaryText)
    }
}

@Composable
private fun EmptyHint() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 24.dp)
    ) {
        Icon(
            Icons.Filled.ChatBubbleOutline, null,
            tint = SecondaryText.copy(alpha = 0.35f), modifier = Modifier.size(64.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text("New conversation", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Enter a number or pick contacts to start a private, encrypted thread. You can add more than one.",
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
        )
    }
}

/**
 * A dedicated full-screen chooser for the private, encrypted address book. Multiple contacts
 * can be ticked at once; "Done" hands the whole selection back to the composer. No system
 * access, no permission — everything comes from the on-device encrypted book.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactPickerScreen(
    preselected: List<String>,
    onBack: () -> Unit,
    onDone: (List<String>) -> Unit
) {
    val contacts by ContactStore.contacts.collectAsState()
    val selected = remember { mutableStateListOf<String>().apply { addAll(preselected) } }

    GlassScaffold(
        topBar = {
            AppHeader(
                title = "Add recipients",
                subtitle = if (selected.isEmpty()) "Choose one or more" else "${selected.size} selected",
                subtitleColor = if (selected.isEmpty()) SecondaryText else Accent,
                onBack = onBack,
                modifier = Modifier.barBackdrop(),
                actions = {
                    TextButton(onClick = { onDone(selected.toList()) }) {
                        Text("Done", fontWeight = FontWeight.SemiBold, color = Accent)
                    }
                }
            )
        }
    ) { padding ->
        if (contacts.isEmpty()) {
            Column(
                Modifier.padding(padding).fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.Contacts, null, tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(64.dp))
                Spacer(Modifier.height(14.dp))
                Text("No saved contacts", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Add people under Settings ▸ Contacts — they're stored encrypted on this device only. " +
                        "Meanwhile you can still type a number directly.",
                    fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.clearOfBars()) {
                items(contacts, key = { it.id }) { c ->
                    val isChecked = c.number in selected
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                if (isChecked) selected.remove(c.number) else selected.add(c.number)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(avatarFill(c.name.ifBlank { c.number })),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                c.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                                color = OnAvatar, fontSize = 18.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name.ifBlank { c.number }, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (c.name.isNotBlank()) {
                                Text(c.number, fontSize = 13.sp, color = SecondaryText, maxLines = 1)
                            }
                        }
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = {
                                if (isChecked) selected.remove(c.number) else selected.add(c.number)
                            }
                        )
                    }
                    HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 72.dp))
                }
            }
        }
    }
}
