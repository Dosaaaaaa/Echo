package com.veil.vault.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.vault.data.ContactStore
import com.veil.vault.data.PrivateContact
import com.veil.vault.ui.theme.AccentGreen
import com.veil.vault.ui.theme.Divider
import com.veil.vault.ui.theme.SecondaryText

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ContactsListScreen(
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit
) {
    val all by ContactStore.contacts.collectAsState()
    var query by remember { mutableStateOf("") }

    val filtered = remember(all, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) all
        else all.filter { c ->
            c.name.lowercase().contains(q) ||
                c.phones.any { it.value.lowercase().contains(q) } ||
                c.emails.any { it.value.lowercase().contains(q) }
        }
    }
    val favorites = remember(filtered) { filtered.filter { it.favorite } }
    val sections = remember(filtered) {
        filtered.groupBy { sectionKey(it) }.toSortedMap(compareBy { if (it == "#") "￿" else it })
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppHeader(
                title = "Contacts",
                subtitle = if (all.isEmpty()) "Encrypted on this device" else "${all.size} saved · encrypted",
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, "Settings", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onAdd) {
                        Icon(Icons.Filled.Add, "Add contact", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (all.isNotEmpty()) {
                SearchField(query, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }

            if (all.isEmpty()) {
                EmptyBook(onAdd)
            } else if (filtered.isEmpty()) {
                NoResults(query)
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp, top = 4.dp)) {
                    if (favorites.isNotEmpty() && query.isBlank()) {
                        item(key = "hdr-fav") { SectionHeader("Favorites", leadingStar = true) }
                        items(favorites, key = { "fav-${it.id}" }) { c ->
                            ContactRow(c, onClick = { onOpen(c.id) })
                            RowDivider()
                        }
                    }
                    sections.forEach { (letter, people) ->
                        item(key = "hdr-$letter") { SectionHeader(letter) }
                        items(people, key = { it.id }) { c ->
                            ContactRow(c, onClick = { onOpen(c.id) })
                            RowDivider()
                        }
                    }
                }
            }
        }
    }
}

private fun sectionKey(c: PrivateContact): String {
    val ch = c.displayName.trim().firstOrNull() ?: return "#"
    return if (ch.isLetter()) ch.uppercaseChar().toString() else "#"
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)),
        placeholder = { Text("Search", color = SecondaryText) },
        leadingIcon = { Icon(Icons.Filled.Search, null, tint = SecondaryText) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent
        )
    )
}

@Composable
private fun SectionHeader(text: String, leadingStar: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingStar) {
            Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text.uppercase(),
            fontSize = 12.sp,
            letterSpacing = 0.6.sp,
            fontWeight = FontWeight.SemiBold,
            color = SecondaryText
        )
    }
}

@Composable
private fun ContactRow(c: PrivateContact, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(c.displayName, size = 48)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                c.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (c.secondaryLine.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(c.secondaryLine, fontSize = 14.sp, color = SecondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (c.favorite) {
            Icon(Icons.Filled.Star, "Favorite", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 78.dp))
}

@Composable
private fun EmptyBook(onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.PersonOutline, null, tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text("Your vault is empty", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add people here to keep their details encrypted on this device. No sync, no cloud, no system access — fully private.",
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAdd) {
            Icon(Icons.Filled.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Add contact")
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, tint = AccentGreen, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("AES-256, hardware-backed key", fontSize = 12.sp, color = SecondaryText)
        }
    }
}

@Composable
private fun NoResults(query: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.Search, null, tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text("No matches for “$query”", fontSize = 15.sp, color = SecondaryText)
    }
}
