package com.veil.messages.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.veil.messages.R
import com.veil.messages.data.Channel
import com.veil.messages.data.Conversation
import com.veil.messages.data.Drafts
import com.veil.messages.data.Muted
import com.veil.messages.data.PhoneNumbers
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider

/** Threads put away by hand. Nothing here is ever emptied, and search finds all of it. */
@Composable
fun ArchiveScreen(
    conversations: List<Conversation>,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onUnarchive: (conversationId: String) -> Unit,
    onToggleMute: (address: String) -> Unit,
    onDelete: (conversationId: String) -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var actionsFor by remember { mutableStateOf<Conversation?>(null) }
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }
    val drafts by Drafts.drafts.collectAsState()
    val muted by Muted.keys.collectAsState()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AppHeader(
                title = stringResource(R.string.archive_title),
                subtitle = stringResource(R.string.archive_subtitle),
                onBack = onBack,
                modifier = Modifier.barBackdrop()
            )
        }
    ) { padding ->
        if (conversations.isEmpty()) {
            EmptyFolder(
                Icons.Filled.Archive,
                stringResource(R.string.archive_empty_title), stringResource(R.string.archive_empty_body),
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

    actionsFor?.let { convo ->
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = { Text(rememberDisplayName(convo.title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    SheetAction(stringResource(R.string.unarchive_action)) { onUnarchive(convo.id); actionsFor = null }
                    HorizontalDivider(color = Divider)
                    if (convo.channel == Channel.SMS) {
                        val isMuted = PhoneNumbers.key(convo.title) in muted
                        SheetAction(stringResource(if (isMuted) R.string.unmute_action else R.string.mute_action)) {
                            onToggleMute(convo.title); actionsFor = null
                        }
                        HorizontalDivider(color = Divider)
                    }
                    SheetAction(stringResource(R.string.delete_conversation), color = DangerRed) {
                        pendingDelete = convo; actionsFor = null
                    }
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
