package com.veil.messages.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.data.Conversation
import com.veil.messages.ui.theme.AccentGradient
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.avatarGradient
import com.veil.messages.ui.theme.iMessageBlue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationListScreen(
    conversations: List<Conversation>,
    onOpen: (String) -> Unit,
    onCompose: () -> Unit,
    onContacts: () -> Unit,
    onSettings: () -> Unit,
    onDelete: (String) -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkUnread: (String) -> Unit
) {
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }
    var actionsFor by remember { mutableStateOf<Conversation?>(null) }
    val unreadTotal = conversations.sumOf { it.unreadCount }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // A quiet, living subtitle — gives the header a sense of state without
            // shouting. Reads "premium dashboard" rather than "app".
            AppHeader(
                title = "Messages",
                subtitle = if (unreadTotal > 0) "$unreadTotal unread" else "All caught up",
                subtitleColor = if (unreadTotal > 0) iMessageBlue else SecondaryText,
                actions = {
                    IconButton(onClick = onContacts) {
                        Icon(Icons.Filled.People, "Contacts", tint = iMessageBlue)
                    }
                    IconButton(onClick = onCompose) {
                        Icon(Icons.Filled.Edit, "New message", tint = iMessageBlue)
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, "Settings", tint = iMessageBlue)
                    }
                }
            )
        }
    ) { padding ->
        if (conversations.isEmpty()) {
            EmptyInbox(Modifier.padding(padding))
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(conversations, key = { it.id }) { convo ->
                    Column(Modifier.animateItem()) {
                        ConversationRow(
                            convo = convo,
                            onClick = { onOpen(convo.id) },
                            onLongClick = { actionsFor = convo }
                        )
                        HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 92.dp))
                    }
                }
            }
        }
    }

    // Long-press action sheet: toggle read/unread or delete.
    actionsFor?.let { convo ->
        val name = rememberDisplayName(convo.title)
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    val readLabel = if (convo.hasUnread) "Mark as read" else "Mark as unread"
                    Text(
                        readLabel,
                        fontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                if (convo.hasUnread) onMarkRead(convo.id) else onMarkUnread(convo.id)
                                actionsFor = null
                            }
                            .padding(vertical = 14.dp)
                    )
                    HorizontalDivider(color = Divider)
                    Text(
                        "Delete conversation",
                        fontSize = 16.sp, color = DangerRed,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { pendingDelete = convo; actionsFor = null }
                            .padding(vertical = 14.dp)
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { actionsFor = null }) { Text("Cancel") } }
        )
    }

    pendingDelete?.let { convo ->
        val name = rememberDisplayName(convo.title)
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete conversation?") },
            text = {
                Text("This permanently deletes your chat with $name and all of its messages from this device. This can't be undone.")
            },
            confirmButton = {
                TextButton(onClick = { onDelete(convo.id); pendingDelete = null }) {
                    Text("Delete", color = DangerRed)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(convo: Conversation, onClick: () -> Unit, onLongClick: () -> Unit) {
    val name = rememberDisplayName(convo.title)
    val unread = convo.hasUnread

    // A whisper of accent tint slides in behind unread threads — enough to draw
    // the eye, never enough to look like a highlight. Animated so a thread
    // settling to "read" fades out gracefully instead of snapping.
    val rowTint by animateColorAsState(
        targetValue = if (unread) iMessageBlue.copy(alpha = 0.06f) else Color.Transparent,
        label = "rowTint"
    )

    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(rowTint)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Leading status dot: a single accent bead marks an unread thread and
        // vanishes once read. It keeps a fixed slot so read and unread rows share
        // the same grid — the quiet, deliberate look of a premium inbox.
        Box(Modifier.width(12.dp), contentAlignment = Alignment.Center) {
            if (unread) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(AccentGradient))
            }
        }
        Avatar(name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                convo.lastMessage?.body?.replace("\n", " ") ?: "",
                fontSize = 15.sp,
                color = if (unread) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f) else SecondaryText,
                fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        // Trailing meta: timestamp, and for unread threads a soft count badge.
        Column(horizontalAlignment = Alignment.End) {
            Text(
                Format.stamp(convo.lastTimestamp), fontSize = 12.sp,
                color = if (unread) iMessageBlue else SecondaryText,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal
            )
            if (unread) {
                Spacer(Modifier.height(6.dp))
                UnreadBadge(convo.unreadCount)
            }
        }
    }
}

/** The unread count, set in a gradient pill — the inbox's one moment of colour. */
@Composable
private fun UnreadBadge(count: Int) {
    Box(
        Modifier
            .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
            .clip(CircleShape)
            .background(AccentGradient)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (count > 99) "99+" else count.toString(),
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun Avatar(title: String) {
    Box(
        Modifier.size(52.dp)
            .shadow(4.dp, CircleShape)
            .clip(CircleShape)
            .background(avatarGradient(title)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
            color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun EmptyInbox(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.ChatBubbleOutline, null, tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text("No messages yet", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Incoming texts appear here automatically. Everything stays encrypted on this device — fully offline.",
            fontSize = 14.sp, color = SecondaryText,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}
