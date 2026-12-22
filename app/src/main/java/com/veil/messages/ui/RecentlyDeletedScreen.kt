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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.Deleted
import com.veil.messages.data.Trash
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.iMessageBlue

/**
 * What was deleted in the last thirty days, one row per deletion, each with the time it has left.
 *
 * Tapping a row asks what to do with it rather than opening it: there is nothing to reply to in
 * here, and putting a conversation back is how to read it.
 */
@Composable
fun RecentlyDeletedScreen(
    items: List<Deleted>,
    onRestore: (String) -> Unit,
    onDeleteNow: (String) -> Unit,
    onEmpty: () -> Unit,
    onBack: () -> Unit
) {
    var actionsFor by remember { mutableStateOf<Deleted?>(null) }
    var confirmDelete by remember { mutableStateOf<Deleted?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppHeader(
                title = stringResource(R.string.trash_title),
                subtitle = pluralStringResource(R.plurals.trash_subtitle, Trash.KEEP_DAYS, Trash.KEEP_DAYS),
                onBack = onBack,
                modifier = Modifier.barBackdrop(),
                actions = {
                    if (items.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) {
                        Text(stringResource(R.string.trash_empty_action), color = iMessageBlue)
                    }
                }
            )
        }
    ) { padding ->
        if (items.isEmpty()) {
            NothingDeleted(Modifier.padding(padding))
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.clearOfBars(top = 4.dp, bottom = 4.dp)) {
                items(items, key = { it.id }) { entry ->
                    DeletedRow(entry, onClick = { actionsFor = entry }, modifier = Modifier.animateItem())
                }
            }
        }
    }

    actionsFor?.let { entry ->
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = {
                Text(rememberDisplayName(entry.conversation.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            text = {
                Column {
                    Text(
                        stringResource(R.string.trash_restore),
                        fontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onRestore(entry.id); actionsFor = null }
                            .padding(vertical = 14.dp)
                    )
                    HorizontalDivider(color = Divider)
                    Text(
                        stringResource(R.string.trash_delete_now),
                        fontSize = 16.sp, color = DangerRed,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { confirmDelete = entry; actionsFor = null }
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

    confirmDelete?.let { entry ->
        ConfirmForGood(
            title = stringResource(R.string.trash_delete_now_title),
            action = stringResource(R.string.delete_action),
            onConfirm = { onDeleteNow(entry.id); confirmDelete = null },
            onDismiss = { confirmDelete = null }
        )
    }

    if (confirmEmpty) {
        ConfirmForGood(
            title = stringResource(R.string.trash_empty_title),
            action = stringResource(R.string.trash_empty_action),
            onConfirm = { onEmpty(); confirmEmpty = false },
            onDismiss = { confirmEmpty = false }
        )
    }
}

/** The one place left in Echo where deleting cannot be taken back, so it is the one that says so. */
@Composable
private fun ConfirmForGood(title: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(stringResource(R.string.trash_for_good_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action, color = DangerRed) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun DeletedRow(entry: Deleted, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val name = rememberDisplayName(entry.conversation.title)
    val count = entry.conversation.messages.size
    val left = Trash.daysLeft(entry.deletedAt)
    Column(modifier.clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(name)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    entry.conversation.lastMessage?.body.orEmpty().replace("\n", " "),
                    fontSize = 15.sp, color = SecondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(
                        R.string.trash_row_meta,
                        pluralStringResource(R.plurals.message_count, count, count),
                        pluralStringResource(R.plurals.trash_days_left, left, left)
                    ),
                    fontSize = 13.sp, color = SecondaryText
                )
            }
        }
        HorizontalDivider(color = Divider, modifier = Modifier.padding(start = 80.dp))
    }
}

@Composable
private fun NothingDeleted(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.DeleteOutline, null,
            tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(64.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.trash_nothing_title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.trash_nothing_body),
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
        )
    }
}
