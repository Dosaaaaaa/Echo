package com.veil.messages.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.data.Conversation
import com.veil.messages.data.Message
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.QuickReplies
import com.veil.messages.ui.theme.AccentGradient
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.avatarGradient
import com.veil.messages.ui.theme.iMessageBlue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    conversation: Conversation?,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onDeleteConversation: () -> Unit,
    onDeleteMessage: (String) -> Unit
) {
    val messages = conversation?.messages?.sortedBy { it.timestamp } ?: emptyList()
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    val title = conversation?.title?.let { rememberDisplayName(it) } ?: ""
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDeleteChat by remember { mutableStateOf(false) }
    var pendingMessage by remember { mutableStateOf<Message?>(null) }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = iMessageBlue)
                    }
                    if (conversation != null) {
                        // A small avatar anchors the thread and echoes the inbox row.
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(avatarGradient(title)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        conversation?.channel?.let {
                            Text(Format.channelLabel(it), fontSize = 12.sp, color = SecondaryText)
                        }
                    }
                    if (conversation != null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, "More", tint = iMessageBlue)
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Delete conversation", color = DangerRed) },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Delete, null, tint = DangerRed)
                                    },
                                    onClick = { menuOpen = false; confirmDeleteChat = true }
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = Divider)
            }
        },
        bottomBar = {
            if (conversation != null) {
                val quickReplies by QuickReplies.replies.collectAsState()
                Column(Modifier.navigationBarsPadding().imePadding()) {
                    HorizontalDivider(color = Divider)
                    // Tap-to-send canned replies for quick responses (e.g. "Can't talk right now").
                    if (quickReplies.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            quickReplies.forEach { text ->
                                AssistChip(
                                    onClick = { onSend(text) },
                                    label = { Text(text, maxLines = 1) }
                                )
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextField(
                            value = draft,
                            onValueChange = { draft = it },
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)),
                            placeholder = { Text("Message", color = SecondaryText) },
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        GradientSendButton(
                            enabled = draft.isNotBlank(),
                            onSend = { onSend(draft.trim()); draft = "" }
                        )
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            itemsIndexed(messages, key = { _, m -> m.id }) { i, msg ->
                val prev = messages.getOrNull(i - 1)
                val next = messages.getOrNull(i + 1)
                val firstOfGroup = prev == null || prev.incoming != msg.incoming
                val lastOfGroup = next == null || next.incoming != msg.incoming
                MessageBubble(
                    msg = msg,
                    firstOfGroup = firstOfGroup,
                    lastOfGroup = lastOfGroup,
                    onLongClick = { pendingMessage = msg },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }

    if (confirmDeleteChat) {
        AlertDialog(
            onDismissRequest = { confirmDeleteChat = false },
            title = { Text("Delete conversation?") },
            text = { Text("This permanently deletes this chat and all of its messages from this device. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDeleteChat = false; onDeleteConversation() }) {
                    Text("Delete", color = DangerRed)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteChat = false }) { Text("Cancel") } }
        )
    }

    pendingMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { pendingMessage = null },
            title = { Text("Delete message?") },
            text = { Text("This permanently removes this message from this device.") },
            confirmButton = {
                TextButton(onClick = { onDeleteMessage(msg.id); pendingMessage = null }) {
                    Text("Delete", color = DangerRed)
                }
            },
            dismissButton = { TextButton(onClick = { pendingMessage = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    msg: Message,
    firstOfGroup: Boolean,
    lastOfGroup: Boolean,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOut = !msg.incoming
    val textColor = if (isOut) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    val background: Brush =
        if (isOut) AccentGradient else SolidColor(MaterialTheme.colorScheme.surfaceVariant)

    // Round on all corners; only the last bubble of a run grows a tail on the
    // sender's side. Stacked bubbles then read as one calm unit.
    val tail = 6.dp
    val r = 20.dp
    val shape = RoundedCornerShape(
        topStart = r, topEnd = r,
        bottomStart = if (!isOut && lastOfGroup) tail else r,
        bottomEnd = if (isOut && lastOfGroup) tail else r
    )

    Column(
        modifier.fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = if (firstOfGroup) 10.dp else 2.dp),
        horizontalAlignment = if (isOut) Alignment.End else Alignment.Start
    ) {
        Box(
            Modifier.widthIn(max = 300.dp)
                .shadow(elevation = 1.dp, shape = shape, clip = false)
                .clip(shape)
                .background(background)
                .combinedClickable(onClick = {}, onLongClick = onLongClick)
                .padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Text(msg.body, fontSize = 16.sp, color = textColor)
        }
        // Time + delivery state only on the trailing bubble of a group, to avoid clutter.
        if (lastOfGroup) {
            val statusLabel = when {
                !isOut -> ""
                msg.status == MsgStatus.SENDING -> " · Sending…"
                msg.status == MsgStatus.SENT -> " · Sent"
                msg.status == MsgStatus.DELIVERED -> " · Delivered"
                msg.status == MsgStatus.FAILED -> " · Failed"
                else -> ""
            }
            Text(
                Format.fullTime(msg.timestamp) + statusLabel,
                fontSize = 11.sp,
                color = if (msg.status == MsgStatus.FAILED) DangerRed else SecondaryText,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}
