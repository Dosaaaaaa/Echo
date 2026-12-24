package com.veil.messages.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.BlockedBy
import com.veil.messages.data.Conversation
import com.veil.messages.data.Drafts
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.iMessageBlue

/**
 * Threads whose sender is blocked, in Echo or in the phone's own settings.
 *
 * A block files texts here instead of throwing them away, so this is where to look for
 * anything a blocked number sent — read it, unblock the sender, or delete it. It is
 * not a bin: nothing in it is ever emptied automatically.
 */
@Composable
fun SpamScreen(
    conversations: List<Conversation>,
    blockedBy: (address: String) -> BlockedBy?,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onUnblock: (address: String) -> Unit,
    onDelete: (conversationId: String) -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var actionsFor by remember { mutableStateOf<Conversation?>(null) }
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }
    val drafts by Drafts.drafts.collectAsState()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AppHeader(
                title = stringResource(R.string.spam_title),
                subtitle = stringResource(R.string.spam_subtitle),
                onBack = onBack,
                modifier = Modifier.barBackdrop()
            )
        }
    ) { padding ->
        if (conversations.isEmpty()) {
            EmptyFolder(
                Icons.Filled.Block,
                stringResource(R.string.spam_empty_title), stringResource(R.string.spam_empty_body),
                Modifier.padding(padding)
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.clearOfBars(top = 4.dp, bottom = 4.dp)) {
                items(conversations, key = { it.id }) { convo ->
                    ConversationEntry(
                        convo = convo, isPinned = false, draft = drafts[convo.id].orEmpty(),
                        onOpen = onOpen,
                        onLongClick = { actionsFor = convo },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    // Long-press: unblock, or delete. A number blocked in the phone's settings can only be
    // unblocked there, and the sheet says so rather than offering a button that cannot work.
    actionsFor?.let { convo ->
        val name = rememberDisplayName(convo.title)
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    if (blockedBy(convo.title) == BlockedBy.PHONE) {
                        Text(
                            stringResource(R.string.blocked_by_phone_short),
                            fontSize = 16.sp, color = SecondaryText,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)
                        )
                    } else {
                        Text(
                            stringResource(R.string.unblock_action),
                            fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onUnblock(convo.title); actionsFor = null }
                                .padding(vertical = 14.dp)
                        )
                    }
                    HorizontalDivider(color = Divider)
                    Text(
                        stringResource(R.string.delete_conversation),
                        fontSize = 16.sp, color = DangerRed,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { pendingDelete = convo; actionsFor = null }
                            .padding(vertical = 14.dp)
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { actionsFor = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    pendingDelete?.let { convo ->
        DeleteConversationDialog(
            name = rememberDisplayName(convo.title),
            onConfirm = { onDelete(convo.id); pendingDelete = null },
            onDismiss = { pendingDelete = null }
        )
    }
}

/** Asked before blocking, from the inbox or from inside a thread. */
@Composable
internal fun BlockDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.block_confirm_title, name)) },
        text = { Text(stringResource(R.string.block_confirm_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.block_action), color = DangerRed) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/**
 * Under a blocked thread's header: why it has gone quiet, and for Echo's own block, the way
 * back. A thread in Spam that looked like any other would leave someone wondering why its
 * texts stopped making a sound.
 */
@Composable
internal fun BlockedNotice(blockedBy: BlockedBy, onUnblock: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Block, null, tint = SecondaryText, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(
                if (blockedBy == BlockedBy.ECHO) R.string.blocked_by_echo else R.string.blocked_by_phone
            ),
            fontSize = 13.sp, color = SecondaryText, lineHeight = 17.sp,
            modifier = Modifier.weight(1f).padding(vertical = 6.dp)
        )
        if (blockedBy == BlockedBy.ECHO) {
            TextButton(onClick = onUnblock) {
                Text(stringResource(R.string.unblock_action), color = iMessageBlue, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** What Spam or the archive says when there is nothing in it. */
@Composable
internal fun EmptyFolder(icon: ImageVector, title: String, body: String, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
        )
    }
}
