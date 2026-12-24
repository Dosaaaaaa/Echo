package com.veil.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.Channel
import com.veil.messages.data.Message
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.NO_SUBSCRIPTION
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.FieldFill
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.util.SmsLength

/** Where [query] turns up in a thread, as positions in [messages], oldest first. */
internal fun findIn(messages: List<Message>, query: String): List<Int> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    return messages.indices.filter { messages[it].body.contains(q, ignoreCase = true) }
}

/**
 * Where a thread opens: on the first message not seen yet, or at the end. A dozen texts that
 * arrived overnight are read from the top, and opening on the last one hides that there were more.
 */
internal fun openingRow(messages: List<Message>, firstUnread: String?, rows: Int): Int =
    messages.indexOfFirst { it.id == firstUnread }.takeIf { it >= 0 } ?: (rows - 1).coerceAtLeast(0)

/**
 * Whether a new row should pull the thread down to itself. Someone reading back through old
 * messages keeps their place, unless the new row is their own.
 */
internal fun followsNewRow(lastVisible: Int, rowsBefore: Int, ownRow: Boolean): Boolean =
    ownRow || lastVisible >= rowsBefore - 2

/** The header while a thread is being searched. [at] counts from the newest match. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadSearchBar(
    query: String,
    onQuery: (String) -> Unit,
    at: Int,
    found: Int,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onClose: () -> Unit
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.thread_search_close), tint = Accent)
        }
        TextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(1f).focusRequester(focus).fieldEdge(RoundedCornerShape(14.dp)),
            placeholder = { Text(stringResource(R.string.thread_search_hint), color = SecondaryText, fontSize = 15.sp) },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(fontSize = 15.sp),
            suffix = {
                if (query.isNotBlank()) Text(
                    if (found == 0) stringResource(R.string.thread_search_none)
                    else stringResource(R.string.thread_search_count, at + 1, found),
                    fontSize = 13.sp, color = SecondaryText
                )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = FieldFill, unfocusedContainerColor = FieldFill,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
            )
        )
        IconButton(onClick = onOlder, enabled = at < found - 1) {
            Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.thread_search_older))
        }
        IconButton(onClick = onNewer, enabled = at > 0) {
            Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.thread_search_newer))
        }
    }
}

/** The way back to the end of a thread, for as long as the end is out of sight. */
@Composable
fun ToNewestButton(onClick: () -> Unit, modifier: Modifier = Modifier) = Box(
    // Solid: it floats inside the layer the glass blurs, so there is nothing behind it to blur.
    modifier.size(48.dp).shadow(6.dp, CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
        .clickable(onClick = onClick),
    contentAlignment = Alignment.Center
) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.thread_to_newest), tint = Accent) }

/** Over the first message that had not been seen when the thread was opened. */
@Composable
fun NewMessagesLine() = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    HorizontalDivider(Modifier.weight(1f), color = Accent.copy(alpha = 0.5f))
    Text(
        stringResource(R.string.thread_new_messages), fontSize = 12.sp, fontWeight = FontWeight.Medium,
        color = Accent, modifier = Modifier.padding(horizontal = 10.dp)
    )
    HorizontalDivider(Modifier.weight(1f), color = Accent.copy(alpha = 0.5f))
}

/** Everything Echo knows about one message that its bubble has no room for. */
@Composable
fun MessageDetailsDialog(message: Message, onDismiss: () -> Unit) {
    val size = remember(message.body) { SmsLength.of(message.body) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.details_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Detail(
                    stringResource(if (message.incoming) R.string.details_received else R.string.details_sent),
                    Format.exact(message.timestamp)
                )
                if (message.deliveredAt > 0) {
                    Detail(stringResource(R.string.details_delivered), Format.exact(message.deliveredAt))
                } else if (message.status == MsgStatus.SENT) {
                    Detail(stringResource(R.string.details_delivered), stringResource(R.string.details_no_report))
                }
                if (message.channel == Channel.SMS) {
                    Detail(
                        stringResource(R.string.details_size),
                        pluralStringResource(R.plurals.details_parts, size.parts, size.parts)
                    )
                    // The number Android gives the SIM, not the slot it is in: naming the slot or
                    // the carrier would take a permission.
                    if (message.subscriptionId != NO_SUBSCRIPTION) Detail(
                        stringResource(R.string.details_sim),
                        stringResource(R.string.details_sim_id, message.subscriptionId)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.schedule_close)) } }
    )
}

@Composable
private fun Detail(label: String, value: String) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    Text(label, fontSize = 13.sp, color = SecondaryText)
    Text(value, fontSize = 16.sp)
}

/** Puts a name to a number that has none, in Echo's own address book. */
@Composable
fun NameContactDialog(number: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_contact)) },
        text = {
            OutlinedTextField(
                name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.contact_name)) }, supportingText = { Text(number) }
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
