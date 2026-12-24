package com.veil.messages.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.Conversation
import com.veil.messages.data.Message
import com.veil.messages.ui.theme.SecondaryText

/** Every starred message with the thread it is in, newest first. */
internal fun starredIn(conversations: List<Conversation>): List<Pair<Conversation, Message>> =
    conversations.flatMap { c -> c.messages.filter { it.starred }.map { c to it } }
        .sortedByDescending { it.second.timestamp }

/** The messages worth finding again. Tapping one opens its thread, at that message. */
@Composable
fun StarredScreen(conversations: List<Conversation>, onOpen: (thread: String, message: String) -> Unit, onBack: () -> Unit) {
    val starred = remember(conversations) { starredIn(conversations) }
    // The last star was taken off, and there is nothing left to show.
    LaunchedEffect(starred.isEmpty()) { if (starred.isEmpty()) onBack() }
    GlassScaffold(topBar = {
        AppHeader(
            title = stringResource(R.string.starred_title), subtitle = stringResource(R.string.starred_subtitle),
            onBack = onBack, modifier = Modifier.barBackdrop()
        )
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.clearOfBars(top = 6.dp, bottom = 12.dp)) {
            items(starred, key = { it.second.id }) { (thread, message) ->
                val name = rememberDisplayName(thread.title)
                Column(
                    Modifier.animateItem().fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                        .glass(RoundedCornerShape(20.dp)).clickable { onOpen(thread.id, message.id) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        stringResource(
                            R.string.starred_who_when,
                            if (message.incoming) name else stringResource(R.string.starred_you_to, name),
                            Format.stamp(message.timestamp)
                        ),
                        fontSize = 13.sp, color = SecondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        message.body, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 6, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
