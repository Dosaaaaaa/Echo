package com.veil.messages.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAddAlt
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.data.Contact
import com.veil.messages.data.ContactStore
import com.veil.messages.data.PhoneNumbers
import com.veil.messages.data.Pins
import com.veil.messages.lock.LockState
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.OnAvatar
import com.veil.messages.ui.theme.Positive
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.avatarFill
import com.veil.messages.util.Contacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Private, encrypted address book — add/edit/delete contacts; tap one to message them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    onChats: () -> Unit,
    onVault: (() -> Unit)? = null,
    onMessage: (number: String) -> Unit
) {
    val contacts by ContactStore.contacts.collectAsState()
    val pinnedKeys by Pins.pinned.collectAsState()
    var editing by remember { mutableStateOf<Contact?>(null) }
    var creating by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val matches = remember(contacts, query) { contacts.filter { matchesQuery(it, query) } }
    val pinned = remember(matches, pinnedKeys) { matches.filter { Pins.keyFor(it.number) in pinnedKeys } }
    val others = remember(matches, pinnedKeys) { matches.filterNot { Pins.keyFor(it.number) in pinnedKeys } }

    // Read from the top, or the list opens wherever the row it was showing is among the matches.
    val listState = rememberLazyListState()
    fun search(text: String) { query = text; listState.requestScrollToItem(0) }

    // Back closes an active search before it leaves the address book.
    BackHandler(enabled = query.isNotEmpty()) { search("") }

    // In-app bulk importer. We read the system address book *ourselves* and show an
    // in-app multi-select (with select-all) instead of the system one-at-a-time picker —
    // so the user never leaves the app, the locker isn't tripped, and many contacts can
    // come in at once. Numbers already saved are skipped.
    var importList by remember { mutableStateOf<List<Contacts.SystemContact>?>(null) }
    var loadingImport by remember { mutableStateOf(false) }

    fun loadSystemContacts() {
        loadingImport = true
        scope.launch {
            val all = withContext(Dispatchers.IO) { Contacts.readAllSystemContacts(context) }
            loadingImport = false
            if (all.isEmpty()) {
                Toast.makeText(context, "No contacts with phone numbers found on this phone.", Toast.LENGTH_LONG).show()
            } else {
                importList = all
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) loadSystemContacts()
        else Toast.makeText(context, "Contacts permission is needed to import from your phone.", Toast.LENGTH_LONG).show()
    }

    fun importFromPhone() {
        if (Contacts.hasPermission(context)) {
            loadSystemContacts()
        } else {
            // Permission dialog briefly backgrounds us — don't let that re-lock the app.
            LockState.beginTrustedExcursion()
            permissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    GlassScaffold(
        topBar = {
            Column(Modifier.barBackdrop()) {
                AppHeader(
                    title = "Contacts",
                    subtitle = if (contacts.isEmpty()) null else "${contacts.size} saved",
                    actions = {
                        if (loadingImport) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp, color = Accent
                            )
                            Spacer(Modifier.width(12.dp))
                        } else {
                            IconButton(onClick = { importFromPhone() }) {
                                Icon(Icons.Filled.PersonAddAlt, "Import from phone contacts", tint = Accent)
                            }
                        }
                        IconButton(onClick = { creating = true }) {
                            Icon(Icons.Filled.Add, "Add contact", tint = Accent)
                        }
                    }
                )
                if (contacts.isNotEmpty()) {
                    SearchField(
                        value = query,
                        onValueChange = { search(it) },
                        placeholder = "Search name or number"
                    )
                }
            }
        },
        bottomBar = { TabBar(Tab.CONTACTS, onChats = onChats, onContacts = {}, onVault = onVault) }
    ) { padding ->
        if (contacts.isEmpty()) {
            EmptyContacts(
                modifier = Modifier.padding(padding),
                onAdd = { creating = true },
                onImport = { importFromPhone() }
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = padding.clearOfBars()) {
                item(key = "privacy") {
                    PrivacyNote()
                    HorizontalDivider(color = Divider)
                }
                if (matches.isEmpty()) {
                    item(key = "no-matches") { NoContactMatches(query) }
                } else {
                    // Favourites first, then the rest of the book in alphabetical order.
                    if (pinned.isNotEmpty()) {
                        item(key = "pinned-label") { SectionLabel("Favourites") }
                        items(pinned, key = { it.id }) { c ->
                            ContactEntry(c, isPinned = true, onMessage = onMessage, onEdit = { editing = c })
                        }
                        if (others.isNotEmpty()) item(key = "all-label") { SectionLabel("All contacts") }
                    }
                    items(others, key = { it.id }) { c ->
                        ContactEntry(c, isPinned = false, onMessage = onMessage, onEdit = { editing = c })
                    }
                }
            }
        }
    }

    if (creating) {
        ContactEditor(
            initial = null,
            onDismiss = { creating = false },
            onSave = { name, number -> ContactStore.upsert(name, number); creating = false }
        )
    }
    editing?.let { c ->
        ContactEditor(
            initial = c,
            onDismiss = { editing = null },
            onSave = { name, number -> ContactStore.upsert(name, number, c.id); editing = null }
        )
    }
    importList?.let { all ->
        ImportContactsDialog(
            all = all,
            onDismiss = { importList = null },
            onImport = { selected ->
                val added = ContactStore.importMany(selected.map { it.name to it.number })
                val skipped = selected.size - added
                val msg = when {
                    added == 0 -> "Those contacts are already saved."
                    skipped > 0 -> "Imported $added contact(s); $skipped already saved."
                    else -> "Imported $added contact(s)."
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                importList = null
            }
        )
    }
}

/**
 * In-app multi-select for copying phone contacts into the private encrypted book.
 * Includes a Select-all toggle and per-row checkboxes; nothing is read or written until
 * the user confirms. Stays entirely inside the app so the locker is never disturbed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportContactsDialog(
    all: List<Contacts.SystemContact>,
    onDismiss: () -> Unit,
    onImport: (List<Contacts.SystemContact>) -> Unit
) {
    val selected = remember { mutableStateListOf<Contacts.SystemContact>().apply { addAll(all) } }
    val allSelected = selected.size == all.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import from phone") },
        text = {
            Column {
                Text(
                    "Choose who to copy into your private, encrypted contacts. Nothing syncs back.",
                    fontSize = 13.sp, color = SecondaryText
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            if (allSelected) selected.clear()
                            else { selected.clear(); selected.addAll(all) }
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = allSelected, onCheckedChange = {
                        if (allSelected) selected.clear()
                        else { selected.clear(); selected.addAll(all) }
                    })
                    Text("Select all (${all.size})", fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider(color = Divider)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(all, key = { it.number }) { sc ->
                        val isChecked = sc in selected
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { if (isChecked) selected.remove(sc) else selected.add(sc) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { if (isChecked) selected.remove(sc) else selected.add(sc) }
                            )
                            Spacer(Modifier.width(4.dp))
                            Column(Modifier.weight(1f)) {
                                Text(sc.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(sc.number, fontSize = 13.sp, color = SecondaryText, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onImport(selected.toList()) },
                enabled = selected.isNotEmpty()
            ) { Text("Import (${selected.size})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PrivacyNote() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Lock, null, tint = Positive, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "Stored encrypted on this device only — never synced or uploaded.",
            fontSize = 12.sp, color = SecondaryText
        )
    }
}

/** Whether a contact survives the current search — by name, or by the digits of their number. */
private fun matchesQuery(contact: Contact, query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    if (contact.name.contains(q, ignoreCase = true)) return true
    if (contact.number.contains(q, ignoreCase = true)) return true
    val digits = PhoneNumbers.digits(q)
    return digits.isNotEmpty() && PhoneNumbers.digits(contact.number).contains(digits)
}

/** One contact row plus its hairline — shared by the favourites group and the rest of the book. */
@Composable
private fun ContactEntry(
    contact: Contact,
    isPinned: Boolean,
    onMessage: (String) -> Unit,
    onEdit: () -> Unit
) {
    ContactRow(
        contact = contact,
        isPinned = isPinned,
        onMessage = { onMessage(contact.number) },
        onTogglePin = { Pins.toggle(contact.number) },
        onEdit = onEdit,
        onDelete = { ContactStore.delete(contact.id) }
    )
    HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 80.dp))
}

@Composable
private fun ContactRow(
    contact: Contact,
    isPinned: Boolean,
    onMessage: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { onMessage() }.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val display = contact.name.ifBlank { contact.number }
        Box(
            Modifier.size(48.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(avatarFill(display)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                contact.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                color = OnAvatar, fontSize = 20.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                contact.name.ifBlank { contact.number },
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(contact.number, fontSize = 14.sp, color = SecondaryText, maxLines = 1)
        }
        // Pin is the one-tap action; edit and delete live behind the overflow so the row
        // stays legible on narrow screens.
        IconButton(onClick = onTogglePin) {
            Icon(
                if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                if (isPinned) "Unpin from top" else "Pin to top",
                tint = if (isPinned) Accent else SecondaryText
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, "More", tint = SecondaryText)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Edit") },
                    leadingIcon = { Icon(Icons.Filled.Edit, null) },
                    onClick = { menuOpen = false; onEdit() }
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = DangerRed) },
                    leadingIcon = { Icon(Icons.Filled.Delete, null, tint = DangerRed) },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

/** Shown when a contact search matches nothing. */
@Composable
private fun NoContactMatches(query: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Filled.SearchOff, null, tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(14.dp))
        Text("No contacts match", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Nothing in your address book matches \"${query.trim()}\".",
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactEditor(
    initial: Contact?,
    onDismiss: () -> Unit,
    onSave: (name: String, number: String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var number by remember { mutableStateOf(initial?.number ?: "") }
    val canSave = name.isNotBlank() && number.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New contact" else "Edit contact") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text("Phone number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (canSave) onSave(name.trim(), number.trim()) }, enabled = canSave) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun EmptyContacts(modifier: Modifier, onAdd: () -> Unit, onImport: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.PersonOutline, null, tint = Divider, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text("No contacts yet", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add people here to see their names on messages. Everything stays encrypted on this " +
                "device — no system access, no sync, fully private.",
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAdd) {
            Icon(Icons.Filled.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Add contact")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onImport) {
            Icon(Icons.Filled.PersonAddAlt, null)
            Spacer(Modifier.width(8.dp))
            Text("Import from phone")
        }
    }
}
