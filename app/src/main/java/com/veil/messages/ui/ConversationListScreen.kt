package com.veil.messages.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.Channel
import com.veil.messages.data.ContactStore
import com.veil.messages.data.Conversation
import com.veil.messages.data.Drafts
import com.veil.messages.data.Muted
import com.veil.messages.data.PhoneNumbers
import com.veil.messages.data.Pins
import com.veil.messages.data.Scheduled
import com.veil.messages.data.Trash
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.OnAccent
import com.veil.messages.ui.theme.OnAvatar
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.avatarFill
import com.veil.messages.util.Contacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationListScreen(
    conversations: List<Conversation>,
    onOpen: (String) -> Unit,
    onCompose: () -> Unit,
    onContacts: () -> Unit,
    onVault: (() -> Unit)? = null,
    onSettings: () -> Unit,
    onDelete: (String) -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkUnread: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    spam: List<Conversation> = emptyList(),
    onOpenSpam: () -> Unit = {},
    onBlock: (address: String) -> Unit = {},
    archived: List<Conversation> = emptyList(),
    /** Showing what is archived instead of the inbox. Held above, to still be so after a thread. */
    inArchive: Boolean = false,
    onInArchive: (Boolean) -> Unit = {},
    onArchive: (conversationId: String) -> Unit = {},
    onUnarchive: (conversationId: String) -> Unit = {},
    onToggleMute: (address: String) -> Unit = {},
    deletedMessages: Int = 0,
    onOpenDeleted: () -> Unit = {},
    starred: Int = 0,
    onOpenStarred: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }
    var actionsFor by remember { mutableStateOf<Conversation?>(null) }
    var pendingBlock by remember { mutableStateOf<Conversation?>(null) }
    // These, and how far down the list is, are still so after reading a thread: see AppRoot.
    var query by rememberSaveable { mutableStateOf("") }
    val unreadTotal = conversations.sumOf { it.unreadCount }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    val archivedUnread = archived.sumOf { it.unreadCount }
    val listState = rememberLazyListState()

    // A different set of threads is read from its top. Left alone the list holds on to the row it was
    // showing, wherever that row is in the new set: a search begun further down opened in the middle
    // of what it found, and leaving a filter landed half-way down the inbox. Asked for with the
    // change and not before it, or the list holds on just the same.
    fun showFromTop(change: () -> Unit) { change(); listState.requestScrollToItem(0) }

    // The last unread thread was just opened. An empty list under a filter would look like loss.
    LaunchedEffect(unreadTotal) { if (unreadTotal == 0 && unreadOnly) showFromTop { unreadOnly = false } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val book by ContactStore.contacts.collectAsState()
    val pinnedKeys by Pins.pinned.collectAsState()
    val mutedKeys by Muted.keys.collectAsState()
    val drafts by Drafts.drafts.collectAsState()

    // Search has to resolve names the same way the rows do, or it silently can't find people
    // the inbox is plainly showing: the rows fall back to the *system* address book, so matching
    // on the private book alone missed every thread named from system contacts. Resolved off the
    // main thread in one pass (Contacts.nameFor caches), then searched as plain strings so
    // typing is never blocked on a content-resolver query. Kept with the search, or coming back to
    // one finds nobody by name until they have all been looked up again.
    var names by rememberSaveable { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(conversations, archived, book) {
        names = withContext(Dispatchers.IO) {
            (conversations + archived).associate { it.title to Contacts.nameFor(context, it.title) }
        }
    }
    val matches = remember(conversations, names, query, unreadOnly, inArchive) {
        if (inArchive) emptyList() else conversations.filter { (!unreadOnly || it.hasUnread) && matchesQuery(it, names[it.title].orEmpty(), query) }
    }
    // Archived threads only turn up when they are looked for, or switched to.
    val archivedMatches = remember(archived, names, query, unreadOnly, inArchive) {
        if (!inArchive && (query.isBlank() || unreadOnly)) emptyList()
        else archived.filter { matchesQuery(it, names[it.title].orEmpty(), query) }
    }
    val pinned = remember(matches, pinnedKeys) { matches.filter { Pins.keyFor(it.title) in pinnedKeys } }
    val others = remember(matches, pinnedKeys) { matches.filterNot { Pins.keyFor(it.title) in pinnedKeys } }

    // Not remembered: midnight moves the line without anything else on the screen changing.
    val midnight = Format.startOfDay(System.currentTimeMillis())
    val (today, earlier) = others.partition { it.lastTimestamp >= midnight }

    // Back closes an active search before it backs out of the inbox.
    BackHandler(enabled = unreadOnly) { showFromTop { unreadOnly = false } }
    BackHandler(enabled = inArchive) { showFromTop { onInArchive(false) } }
    BackHandler(enabled = query.isNotEmpty()) { showFromTop { query = "" } }

    GlassScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column(Modifier.barBackdrop()) {
                // A quiet, living subtitle — gives the header a sense of state without
                // shouting. Reads "premium dashboard" rather than "app".
                AppHeader(
                    title = "Messages",
                    subtitle = when {
                        inArchive -> stringResource(R.string.archive_subtitle)
                        unreadTotal > 0 -> "$unreadTotal unread"
                        else -> "All caught up"
                    },
                    subtitleColor = if (unreadTotal > 0 && !inArchive) Accent else SecondaryText,
                    actions = {
                        IconButton(onClick = onCompose) {
                            Icon(Icons.Filled.Edit, "New message", tint = Accent)
                        }
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Filled.Settings, "Settings", tint = Accent)
                        }
                    }
                )
                if (conversations.isNotEmpty() || archived.isNotEmpty()) {
                    SearchField(
                        value = query,
                        onValueChange = { showFromTop { query = it } },
                        placeholder = "Search name, number or message"
                    )
                    // Both are always here, so neither moves under a thumb when the last unread
                    // text is opened.
                    Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InboxChip(
                            stringResource(R.string.inbox_unread_only), unreadOnly,
                            enabled = unreadTotal > 0 || unreadOnly
                        ) { showFromTop { unreadOnly = !unreadOnly; onInArchive(false) } }
                        InboxChip(
                            if (archivedUnread > 0) stringResource(R.string.archive_chip_new, archivedUnread)
                            else stringResource(R.string.archive_title),
                            inArchive
                        ) { showFromTop { unreadOnly = false; onInArchive(!inArchive) } }
                    }
                }
            }
        },
        bottomBar = { TabBar(Tab.CHATS, onChats = {}, onContacts = onContacts, onVault = onVault) }
    ) { padding ->
        when {
            conversations.isEmpty() && spam.isEmpty() && archived.isEmpty() && deletedMessages == 0 ->
                EmptyInbox(Modifier.padding(padding))
            matches.isEmpty() && archivedMatches.isEmpty() && query.isNotBlank() -> NoResults(Modifier.padding(padding), query)
            inArchive && archived.isEmpty() -> EmptyFolder(
                Icons.Filled.Archive,
                stringResource(R.string.archive_empty_title), stringResource(R.string.archive_empty_body),
                Modifier.padding(padding)
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = padding.clearOfBars(top = 6.dp, bottom = 6.dp)
            ) {
                // Favourites ride at the top, above the reverse-chronological inbox.
                // A search wants to be read, so there they are rows like the rest.
                if (pinned.isNotEmpty() && query.isBlank() && !unreadOnly) {
                    item(key = "pinned") {
                        PinnedCircles(pinned, drafts, mutedKeys, onOpen, onLongClick = { actionsFor = it })
                    }
                } else if (pinned.isNotEmpty()) {
                    item(key = "pinned-label") { SectionLabel(stringResource(R.string.inbox_pinned)) }
                    items(pinned, key = { it.id }) { convo ->
                        ConversationEntry(
                            convo = convo, isPinned = true, draft = drafts[convo.id].orEmpty(),
                            onOpen = onOpen,
                            onLongClick = { actionsFor = convo },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
                listOf("today" to today, "earlier" to earlier).forEach { (key, threads) ->
                    if (threads.isEmpty()) return@forEach
                    item(key = key) {
                        SectionLabel(stringResource(if (key == "today") R.string.day_today else R.string.inbox_earlier))
                    }
                    items(threads, key = { it.id }) { convo ->
                        SwipeActions(
                            unread = convo.hasUnread,
                            onRead = { if (convo.hasUnread) onMarkRead(convo.id) else onMarkUnread(convo.id) },
                            onArchive = { onArchive(convo.id) },
                            modifier = Modifier.animateItem()
                        ) {
                            ConversationEntry(
                                convo = convo, isPinned = false, draft = drafts[convo.id].orEmpty(),
                                onOpen = onOpen,
                                onLongClick = { actionsFor = convo }
                            )
                        }
                    }
                }
                if (archivedMatches.isNotEmpty()) {
                    if (!inArchive) item(key = "archived-label") { SectionLabel(stringResource(R.string.archive_title)) }
                    items(archivedMatches, key = { it.id }) { convo ->
                        ConversationEntry(
                            convo = convo, isPinned = false, draft = drafts[convo.id].orEmpty(),
                            onOpen = onOpen,
                            onLongClick = { actionsFor = convo },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
                if (starred > 0 && query.isBlank() && !inArchive) {
                    item(key = "starred") {
                        FolderEntry(
                            Icons.Filled.Star, stringResource(R.string.starred_title),
                            pluralStringResource(R.plurals.message_count, starred, starred),
                            onOpenStarred, Modifier.animateItem()
                        )
                    }
                }
                // At the foot of the list: always there while Spam holds anything, never in
                // the way of the threads that matter. Not a search result — search is for
                // the inbox.
                if (spam.isNotEmpty() && query.isBlank() && !inArchive) {
                    item(key = "spam") {
                        ThreadsEntry(
                            Icons.Filled.Block, stringResource(R.string.spam_title),
                            spam, onOpenSpam, Modifier.animateItem()
                        )
                    }
                }
                if (deletedMessages > 0 && query.isBlank() && !inArchive) {
                    item(key = "deleted") {
                        FolderEntry(
                            Icons.Filled.DeleteOutline,
                            stringResource(R.string.trash_title),
                            pluralStringResource(R.plurals.message_count, deletedMessages, deletedMessages),
                            onOpenDeleted,
                            Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }

    // Long-press action sheet: pin, toggle read/unread, mute, archive, block or delete.
    actionsFor?.let { convo ->
        val name = rememberDisplayName(convo.title)
        val isPinned = Pins.keyFor(convo.title) in pinnedKeys
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                // Six rows are taller than a phone held sideways.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        if (isPinned) "Unpin from top" else "Pin to top",
                        fontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                onTogglePin(convo.title)
                                actionsFor = null
                                // The pinned group is inserted *above* the current rows, and a
                                // LazyColumn holds its anchor — so without this the thread you
                                // just pinned scrolls off the top and reads as "it vanished".
                                scope.launch { listState.animateScrollToItem(0) }
                            }
                            .padding(vertical = 14.dp)
                    )
                    HorizontalDivider(color = Divider)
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
                    val isArchived = archived.any { it.id == convo.id }
                    SheetAction(stringResource(if (isArchived) R.string.unarchive_action else R.string.archive_action)) {
                        if (isArchived) onUnarchive(convo.id) else onArchive(convo.id)
                        actionsFor = null
                    }
                    // Only a texter can be muted or blocked; a local note has no sender.
                    if (convo.channel == Channel.SMS) {
                        HorizontalDivider(color = Divider)
                        val isMuted = PhoneNumbers.key(convo.title) in mutedKeys
                        SheetAction(stringResource(if (isMuted) R.string.unmute_action else R.string.mute_action)) {
                            onToggleMute(convo.title)
                            actionsFor = null
                        }
                        HorizontalDivider(color = Divider)
                        Text(
                            stringResource(R.string.block_action),
                            fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { pendingBlock = convo; actionsFor = null }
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
            dismissButton = { TextButton(onClick = { actionsFor = null }) { Text("Cancel") } }
        )
    }

    pendingDelete?.let { convo ->
        DeleteConversationDialog(
            name = rememberDisplayName(convo.title),
            onConfirm = { onDelete(convo.id); pendingDelete = null },
            onDismiss = { pendingDelete = null }
        )
    }

    pendingBlock?.let { convo ->
        BlockDialog(
            name = rememberDisplayName(convo.title),
            onConfirm = { onBlock(convo.title); pendingBlock = null },
            onDismiss = { pendingBlock = null }
        )
    }
}

/** One line of a long-press sheet. */
@Composable
internal fun SheetAction(label: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Text(
        label, fontSize = 16.sp, color = color,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)
    )
}

/** Asked before a whole thread goes, from the inbox, from Spam or from inside it. */
@Composable
internal fun DeleteConversationDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_conversation_title)) },
        text = {
            Text(
                stringResource(
                    R.string.delete_conversation_body, name,
                    pluralStringResource(R.plurals.trash_kept_for, Trash.KEEP_DAYS, Trash.KEEP_DAYS)
                )
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete_action), color = DangerRed) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/**
 * Whether a thread should survive the current search. Matches the saved contact name, the
 * raw address, the number's digits (so "555 1234" finds "+1 (555) 1234") or any message text.
 */
private fun matchesQuery(convo: Conversation, name: String, query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    if (name.contains(q, ignoreCase = true)) return true
    if (convo.title.contains(q, ignoreCase = true)) return true
    val digits = PhoneNumbers.digits(q)
    if (digits.isNotEmpty() && PhoneNumbers.digits(convo.title).contains(digits)) return true
    return convo.messages.any { it.body.contains(q, ignoreCase = true) }
}

/**
 * A row that can be pushed aside: left to archive, right to mark read or unread. Both are in the
 * long-press sheet too, which is how anyone not able to swipe reaches them, and both can be taken
 * back. Deleting is not here, because it should never be one slip of a thumb away.
 */
@Composable
private fun SwipeActions(
    unread: Boolean,
    onRead: () -> Unit,
    onArchive: () -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable () -> Unit
) {
    // Not Material's SwipeToDismissBox: it asks its question more than once for one swipe, so
    // "mark read" was done and undone in the same movement and the row looked deaf. Here the
    // answer is given once, where the finger lifts.
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(0) }
    // Toward the end of the line is positive, whichever way the language runs.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val side by remember { derivedStateOf { offset.value.compareTo(0f) } }
    Box(
        modifier.onSizeChanged { width = it.width }.draggable(
            state = rememberDraggableState { by -> scope.launch { offset.snapTo(offset.value + by) } },
            orientation = Orientation.Horizontal,
            reverseDirection = rtl,
            onDragStopped = {
                // A deliberate push, well past what scrolling with a slanted thumb produces.
                val far = width * 0.4f
                if (width > 0 && offset.value >= far) onRead()
                else if (width > 0 && offset.value <= -far) onArchive()
                offset.animateTo(0f)
            }
        )
    ) {
        if (side != 0) Row(
            Modifier.matchParentSize().padding(horizontal = 28.dp),
            horizontalArrangement = if (side < 0) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (side < 0) Icons.Filled.Archive
                else if (unread) Icons.Filled.Drafts else Icons.Filled.MarkEmailUnread,
                null, tint = Accent
            )
        }
        Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }) { row() }
    }
}

/** One of the switches under the search field. */
@Composable
private fun InboxChip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) = FilterChip(
    selected = selected, enabled = enabled, onClick = onClick, label = { Text(label) }, shape = CircleShape,
    leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
    // Material's own chosen chip is a shade off the page, fainter here than the ones not chosen.
    colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = Accent, selectedLabelColor = OnAccent, selectedLeadingIconColor = OnAccent
    )
)

/** One inbox row on its own pane — shared by the inbox, Spam and the archive. */
@Composable
internal fun ConversationEntry(
    convo: Conversation,
    isPinned: Boolean,
    draft: String,
    onOpen: (String) -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier.padding(horizontal = 12.dp, vertical = 4.dp).glass(RoundedCornerShape(26.dp))) {
        ConversationRow(
            convo = convo,
            isPinned = isPinned,
            draft = draft,
            onClick = { onOpen(convo.id) },
            onLongClick = onLongClick
        )
    }
}

/**
 * The favourites, side by side along the top. What a row would have said in words is said around
 * the circle: a ring for something new, a corner glyph for a half-written reply or a muted
 * thread. All of it is also in the description, for anyone hearing the screen instead.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedCircles(
    pinned: List<Conversation>,
    drafts: Map<String, String>,
    mutedKeys: Set<String>,
    onOpen: (String) -> Unit,
    onLongClick: (Conversation) -> Unit
) {
    val waiting by Scheduled.messages.collectAsState()
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        items(pinned, key = { it.id }) { convo ->
            val name = rememberDisplayName(convo.title)
            val glyph = when {
                waiting.any { it.conversationId == convo.id && it.isHeld(System.currentTimeMillis()) } ->
                    Icons.Filled.ErrorOutline to stringResource(R.string.unsent_label)
                !drafts[convo.id].isNullOrBlank() -> Icons.Filled.Edit to stringResource(R.string.inbox_has_draft)
                convo.channel == Channel.SMS && PhoneNumbers.key(convo.title) in mutedKeys ->
                    Icons.Filled.NotificationsOff to stringResource(R.string.muted_label)
                else -> null
            }
            val said = listOfNotNull(
                stringResource(R.string.inbox_pinned),
                if (convo.hasUnread) pluralStringResource(R.plurals.inbox_unread, convo.unreadCount, convo.unreadCount) else null,
                glyph?.second
            ).joinToString()
            Column(
                Modifier.width(84.dp).clip(RoundedCornerShape(20.dp))
                    .combinedClickable(onClick = { onOpen(convo.id) }, onLongClick = { onLongClick(convo) })
                    .semantics { stateDescription = said }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box {
                    Box(
                        Modifier.size(68.dp).glass(CircleShape)
                            .then(if (convo.hasUnread) Modifier.border(2.5.dp, Accent, CircleShape) else Modifier),
                        contentAlignment = Alignment.Center
                    ) { Avatar(name) }
                    if (glyph != null) Box(
                        Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) { Icon(glyph.first, null, tint = Accent, modifier = Modifier.size(13.dp)) }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (convo.hasUnread) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    convo: Conversation,
    isPinned: Boolean,
    draft: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val name = rememberDisplayName(convo.title)
    val unread = convo.hasUnread
    val mutedKeys by Muted.keys.collectAsState()

    // A whisper of accent tint slides in behind unread threads — enough to draw
    // the eye, never enough to look like a highlight. Animated so a thread
    // settling to "read" fades out gracefully instead of snapping.
    val rowTint by animateColorAsState(
        targetValue = if (unread) Accent.copy(alpha = 0.06f) else Color.Transparent,
        label = "rowTint"
    )

    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(rowTint)
            .padding(start = 6.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Leading status dot: a single accent bead marks an unread thread and
        // vanishes once read. It keeps a fixed slot so read and unread rows share
        // the same grid — the quiet, deliberate look of a premium inbox.
        Box(Modifier.width(12.dp), contentAlignment = Alignment.Center) {
            if (unread) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Accent))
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
            // An unsent draft takes over the preview line — it's the thing the user still
            // has to finish, and it's easy to forget a half-written reply otherwise.
            val draftColor = Accent
            // A scheduled text that did not go comes before either: someone is waiting for it, and
            // its notification may have been swiped away or never allowed.
            val waiting by Scheduled.messages.collectAsState()
            val unsent = waiting.firstOrNull { it.conversationId == convo.id && it.isHeld(System.currentTimeMillis()) }
            val unsentLabel = stringResource(R.string.inbox_unsent)
            val unsentColor = DangerRed
            val preview = remember(draft, convo.lastMessage?.body, draftColor, unsent, unsentLabel, unsentColor) {
                if (unsent != null) buildAnnotatedString {
                    withStyle(SpanStyle(color = unsentColor, fontWeight = FontWeight.Medium)) { append(unsentLabel) }
                    append(" " + unsent.body.replace("\n", " "))
                } else if (draft.isNotBlank()) buildAnnotatedString {
                    withStyle(SpanStyle(color = draftColor, fontWeight = FontWeight.Medium)) {
                        append("Draft: ")
                    }
                    append(draft.replace("\n", " "))
                } else AnnotatedString(convo.lastMessage?.body?.replace("\n", " ") ?: "")
            }
            Text(
                preview,
                fontSize = 15.sp,
                color = if (unread) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f) else SecondaryText,
                fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        // Trailing meta: a glyph for a muted thread and for a favourite, the timestamp, and for unread
        // threads a soft count badge.
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (convo.channel == Channel.SMS && PhoneNumbers.key(convo.title) in mutedKeys) {
                    Icon(
                        Icons.Filled.NotificationsOff, stringResource(R.string.muted_label),
                        tint = SecondaryText, modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                if (isPinned) {
                    Icon(
                        Icons.Filled.PushPin, "Pinned",
                        tint = SecondaryText, modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    Format.stamp(convo.lastTimestamp), fontSize = 12.sp,
                    color = if (unread) Accent else SecondaryText,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal
                )
            }
            if (unread) {
                Spacer(Modifier.height(6.dp))
                UnreadBadge(convo.unreadCount)
            }
        }
    }
}

/**
 * The way into Spam. Quiet on purpose: a blocked number's texts arrive without a
 * sound, and the inbox should not start nagging about them instead — but they are never out of
 * reach.
 */
@Composable
private fun ThreadsEntry(
    icon: ImageVector,
    title: String,
    held: List<Conversation>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val threads = pluralStringResource(R.plurals.spam_entry_threads, held.size, held.size)
    val unread = held.sumOf { it.unreadCount }
    FolderEntry(
        icon,
        title,
        if (unread > 0) stringResource(R.string.spam_entry_with_unread, threads, unread) else threads,
        onClick, modifier
    )
}

/** A row at the foot of the inbox that opens a folder. */
@Composable
private fun FolderEntry(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = SecondaryText, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 13.sp, color = SecondaryText)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
            tint = SecondaryText.copy(alpha = 0.6f), modifier = Modifier.size(22.dp)
        )
    }
}

/** The unread count, set in an accent pill — the inbox's one moment of colour. */
@Composable
private fun UnreadBadge(count: Int) {
    val said = pluralStringResource(R.plurals.inbox_unread, count, count)
    Box(
        Modifier
            .clearAndSetSemantics { contentDescription = said }
            .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
            .clip(CircleShape)
            .background(Accent)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (count > 99) "99+" else count.toString(),
            color = OnAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold
        )
    }
}

@Composable
internal fun Avatar(title: String) {
    Box(
        // The name is always written beside it; its first letter read out alone is noise.
        Modifier.size(52.dp).clearAndSetSemantics {}
            .shadow(4.dp, CircleShape)
            .clip(CircleShape)
            .background(avatarFill(title)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
            color = OnAvatar, fontSize = 21.sp, fontWeight = FontWeight.SemiBold
        )
    }
}

/** Shown when a search matches nothing — never a blank screen with no explanation. */
@Composable
private fun NoResults(modifier: Modifier, query: String) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.SearchOff, null, tint = SecondaryText.copy(alpha = 0.4f), modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("No matches", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Nothing here matches \"${query.trim()}\".",
            fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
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
