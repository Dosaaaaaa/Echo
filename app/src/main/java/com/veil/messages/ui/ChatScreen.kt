package com.veil.messages.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Description
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.Appearance
import com.veil.messages.data.BlockedBy
import com.veil.messages.data.ContactStore
import com.veil.messages.data.Channel
import com.veil.messages.data.Conversation
import com.veil.messages.data.Message
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.PhoneNumbers
import com.veil.messages.data.QuickReplies
import com.veil.messages.data.ScheduledMessage
import com.veil.messages.data.Trash
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.MessageLineHeight
import com.veil.messages.ui.theme.OnAccent
import com.veil.messages.ui.theme.OnAvatar
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.SentFill
import com.veil.messages.ui.theme.avatarFill
import com.veil.messages.ui.theme.surfaceBrush
import com.veil.messages.util.Clip
import com.veil.messages.util.SmsLength
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How far the thread slides aside to show each message's own timestamp. */
private val RevealWidth = 76.dp

/** Padding inside a bubble — needed as a number to map a tap onto the laid-out text. */
private val BubblePadH = 14.dp
private val BubblePadV = 9.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    conversation: Conversation?,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onDeleteConversation: () -> Unit,
    onDeleteMessages: (Set<String>) -> Unit,
    onResend: (Message) -> Unit = {},
    /** Sends a reaction, already written out as the text it goes as. */
    onReact: (String) -> Unit = {},
    onForward: (String) -> Unit = {},
    onStar: (Set<String>, Boolean) -> Unit = { _, _ -> },
    /** Writes the conversation to a file. The warning about what that means has been read. */
    onExport: () -> Unit = {},
    /** The message to open on, for a thread reached through one of its messages. */
    openAt: String? = null,
    blockedBy: BlockedBy? = null,
    onBlock: () -> Unit = {},
    onUnblock: () -> Unit = {},
    muted: Boolean = false,
    onToggleMute: () -> Unit = {},
    archived: Boolean = false,
    onToggleArchive: () -> Unit = {},
    onAutoDelete: () -> Unit = {},
    initialDraft: String = "",
    onDraftChange: (String) -> Unit = {},
    scheduled: List<ScheduledMessage> = emptyList(),
    /** Keeps a text for later. False if it could not be, and then it stays in the composer. */
    onSchedule: (String, Long) -> Boolean = { _, _ -> false },
    onReschedule: (ScheduledMessage, Long) -> Unit = { _, _ -> },
    onSendScheduled: (ScheduledMessage) -> Unit = {},
    onCancelScheduled: (ScheduledMessage) -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    // Reactions arrive as texts of their own, and are drawn on the message they quote.
    val thread = remember(conversation) {
        readReactions(conversation?.messages?.sortedBy { it.timestamp }.orEmpty())
    }
    val messages = thread.shown
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val canReply = conversation == null || conversation.channel != Channel.SMS ||
        PhoneNumbers.isNumber(conversation.title)

    // Held with its cursor, so an emoji goes in where it was being typed. Something typed to a
    // sender that can't be answered, from when the box was offered there, is let go: its draft
    // would mark the thread in the inbox with no box left to clear it from.
    var field by remember(conversation?.id) {
        val text = if (canReply) initialDraft else ""
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    val draft = field.text
    val title = conversation?.title?.let { rememberDisplayName(it) } ?: ""
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDeleteChat by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<Message?>(null) }
    var scheduling by remember { mutableStateOf(false) }
    var scheduledActions by remember { mutableStateOf<ScheduledMessage?>(null) }
    var rescheduling by remember { mutableStateOf<ScheduledMessage?>(null) }
    var pendingDelete by remember { mutableStateOf<Set<String>?>(null) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    val selecting = selection.isNotEmpty()
    var detailsFor by remember { mutableStateOf<Message?>(null) }

    // Opening a thread marks it read a moment later, so what was new has to be noted first.
    val look by Appearance.look.collectAsState()
    var naming by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val firstUnread = remember(conversation?.id) { messages.firstOrNull { it.incoming && !it.read }?.id }

    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // Counted from the newest match, so that a text arriving mid-search does not lose the place.
    var foundAt by remember(query) { mutableIntStateOf(0) }
    val found = remember(messages, query, searching) { if (searching) findIn(messages, query) else emptyList() }
    val foundRow = found.getOrNull(found.size - 1 - foundAt)
    fun closeSearch() { searching = false; query = "" }

    // Dragging the thread right-to-left uncovers every message's timestamp in the gutter that
    // opens on the right; it springs back on release. Held as plain state the drag writes
    // straight into, with the release animation as a cancellable job, so a fast drag never
    // queues behind an animation.
    val maxRevealPx = with(LocalDensity.current) { RevealWidth.toPx() }
    var reveal by remember { mutableFloatStateOf(0f) }
    var settle by remember { mutableStateOf<Job?>(null) }
    fun settleBack() {
        settle = scope.launch { animate(reveal, 0f, animationSpec = spring()) { value, _ -> reveal = value } }
    }

    fun copy(text: String, label: String, confirmation: String) {
        Clip.copy(context, label, text)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(confirmation, duration = SnackbarDuration.Short)
        }
    }

    fun toggleSelected(msg: Message) {
        selection = if (msg.id in selection) selection - msg.id else selection + msg.id
    }

    val resendingLabel = stringResource(R.string.msg_resending)
    fun resend(msg: Message) {
        onResend(msg)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(resendingLabel, duration = SnackbarDuration.Short)
        }
    }

    // The draft outlives the screen, but an encrypted write per keystroke doesn't earn its
    // keep — save once typing pauses, and again on the way out so leaving straight after a
    // keystroke still keeps the text.
    val latestDraft by rememberUpdatedState(draft)
    val saveDraft by rememberUpdatedState(onDraftChange)
    LaunchedEffect(draft) {
        delay(400)
        saveDraft(draft)
    }
    DisposableEffect(Unit) {
        onDispose { saveDraft(latestDraft) }
    }

    // Back leaves the selection before it leaves the thread.
    BackHandler(enabled = searching) { closeSearch() }
    BackHandler(enabled = selecting) { selection = emptySet() }

    GlassScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column(Modifier.barBackdrop().statusBarsPadding()) {
                if (selecting) {
                    // Selection takes the header over entirely, the way a picker should.
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { selection = emptySet() }) {
                            Icon(Icons.Filled.Close, "Cancel selection", tint = Accent)
                        }
                        Text(
                            "${selection.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            val picked = messages.filter { it.id in selection }
                            if (picked.isNotEmpty()) {
                                copy(
                                    picked.joinToString("\n") { it.body },
                                    "Messages",
                                    if (picked.size == 1) "Message copied" else "${picked.size} messages copied"
                                )
                            }
                            selection = emptySet()
                        }) {
                            Icon(Icons.Filled.ContentCopy, "Copy selected", tint = Accent)
                        }
                        IconButton(onClick = {
                            onForward(messages.filter { it.id in selection }.joinToString("\n") { it.body })
                            selection = emptySet()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.Forward, stringResource(R.string.forward_selected), tint = Accent)
                        }
                        IconButton(onClick = { pendingDelete = selection }) {
                            Icon(Icons.Filled.Delete, "Delete selected", tint = DangerRed)
                        }
                    }
                } else if (searching) {
                    ThreadSearchBar(
                        query, { query = it }, at = foundAt, found = found.size,
                        onOlder = { foundAt++ }, onNewer = { foundAt-- }, onClose = { closeSearch() }
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Accent)
                        }
                        if (conversation != null) {
                            // A small avatar anchors the thread and echoes the inbox row.
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(avatarFill(title)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                                    color = OnAvatar, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            conversation?.channel?.let {
                                val label = Format.channelLabel(it)
                                Text(
                                    if (muted) stringResource(R.string.chat_subtitle_muted, label) else label,
                                    fontSize = 12.sp, color = SecondaryText
                                )
                            }
                        }
                        if (conversation != null) {
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Filled.MoreVert, "More", tint = Accent)
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.thread_search)) },
                                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = Accent) },
                                        onClick = { menuOpen = false; searching = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Select messages") },
                                        leadingIcon = { Icon(Icons.Filled.ContentCopy, null, tint = Accent) },
                                        onClick = {
                                            menuOpen = false
                                            messages.lastOrNull()?.let { selection = setOf(it.id) }
                                        }
                                    )
                                    // Nobody by that name anywhere, and a number to give one to.
                                    if (title == conversation.title && conversation.channel == Channel.SMS &&
                                        PhoneNumbers.isNumber(conversation.title)
                                    ) DropdownMenuItem(
                                        text = { Text(stringResource(R.string.add_contact)) },
                                        leadingIcon = { Icon(Icons.Filled.PersonAdd, null, tint = Accent) },
                                        onClick = { menuOpen = false; naming = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.export_text)) },
                                        leadingIcon = { Icon(Icons.Filled.Description, null, tint = Accent) },
                                        onClick = { menuOpen = false; exporting = true }
                                    )
                                    // A blocked thread is in Spam and already silent.
                                    if (blockedBy == null) {
                                        if (conversation.channel == Channel.SMS) DropdownMenuItem(
                                            text = {
                                                Text(stringResource(if (muted) R.string.unmute_action else R.string.mute_action))
                                            },
                                            leadingIcon = { Icon(Icons.Filled.NotificationsOff, null, tint = Accent) },
                                            onClick = { menuOpen = false; onToggleMute() }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(stringResource(if (archived) R.string.unarchive_action else R.string.archive_action))
                                            },
                                            leadingIcon = { Icon(Icons.Filled.Archive, null, tint = Accent) },
                                            onClick = { menuOpen = false; onToggleArchive() }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.retention_menu)) },
                                        leadingIcon = { Icon(Icons.Filled.AutoDelete, null, tint = Accent) },
                                        onClick = { menuOpen = false; onAutoDelete() }
                                    )
                                    // Echo can take back only its own blocks; one made in the
                                    // phone's settings is explained under the header instead.
                                    if (conversation.channel == Channel.SMS && blockedBy != BlockedBy.PHONE) {
                                        val blocking = blockedBy == null
                                        DropdownMenuItem(
                                            text = {
                                                Text(stringResource(if (blocking) R.string.block_action else R.string.unblock_action))
                                            },
                                            leadingIcon = { Icon(Icons.Filled.Block, null, tint = Accent) },
                                            onClick = {
                                                menuOpen = false
                                                if (blocking) confirmBlock = true else onUnblock()
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.delete_conversation), color = DangerRed) },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Delete, null, tint = DangerRed)
                                        },
                                        onClick = { menuOpen = false; confirmDeleteChat = true }
                                    )
                                }
                            }
                        }
                    }
                }
                if (!selecting && blockedBy != null) BlockedNotice(blockedBy, onUnblock)
                if (!GLASS) HorizontalDivider(color = Divider)
            }
        },
        bottomBar = {
            // An empty message box says a text can be sent from here.
            if (!canReply) Text(
                stringResource(R.string.chat_no_reply),
                Modifier.fillMaxWidth().barBackdrop(atFoot = true).navigationBarsPadding().imePadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                fontSize = 13.sp, lineHeight = 18.sp, color = SecondaryText, textAlign = TextAlign.Center
            ) else if (conversation != null) {
                val quickReplies by QuickReplies.replies.collectAsState()
                var emojiOpen by remember { mutableStateOf(false) }
                BackHandler(enabled = emojiOpen) { emojiOpen = false }
                Column {
                    // Floating over the thread rather than part of the bar: the emoji, and canned
                    // replies to put in the box for quick responses (e.g. "Can't talk right now").
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(48.dp).frosted(CircleShape).clickable { emojiOpen = !emojiOpen },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (emojiOpen) Icons.Filled.Close else Icons.Filled.EmojiEmotions,
                                stringResource(if (emojiOpen) R.string.emoji_hide else R.string.emoji_show),
                                tint = Accent
                            )
                        }
                        // Only with something to schedule, so an empty composer offers nothing that
                        // would have to be refused.
                        if (draft.isNotBlank() && conversation.channel == Channel.SMS) Box(
                            Modifier.size(48.dp).frosted(CircleShape).clickable { scheduling = true },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Filled.Schedule, stringResource(R.string.schedule_title), tint = Accent) }
                        if (emojiOpen) EmojiRow { field = field.typed(it) }
                        else Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            quickReplies.forEach { text ->
                                Box(
                                    Modifier.frosted(CircleShape)
                                        .clickable { field = field.withReply(text, quickReplies) }
                                        .heightIn(min = 48.dp).padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
                            }
                        }
                    }
                    Column(Modifier.barBackdrop(atFoot = true).navigationBarsPadding().imePadding()) {
                        if (!GLASS) HorizontalDivider(color = Divider)
                        SegmentCounter(draft)
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextField(
                                value = field,
                                onValueChange = { field = it },
                                modifier = Modifier.weight(1f).fieldEdge(RoundedCornerShape(22.dp)),
                                placeholder = { Text("Message", color = SecondaryText) },
                                maxLines = 5,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default
                                ),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = FieldContainer,
                                    unfocusedContainerColor = FieldContainer,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    disabledIndicatorColor = Color.Transparent
                                )
                            )
                            Spacer(Modifier.width(8.dp))
                            SendButton(
                                enabled = draft.isNotBlank(),
                                onSend = {
                                    val body = draft.trim()
                                    field = TextFieldValue()
                                    emojiOpen = false
                                    saveDraft("")
                                    onSend(body)
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        // A new row scrolls into view, and the thread rises with the keyboard: the list runs under
        // the composer, so without this the message being answered goes behind it. One effect for
        // both, because the keyboard moves on every frame and would keep cutting the scroll short.
        // Each half is written down only once it has finished, so an interrupted one starts over.
        val rows = messages.size + scheduled.size
        val foot = with(LocalDensity.current) { padding.calculateBottomPadding().toPx() }
        var shownRows by remember { mutableIntStateOf(0) }
        var shownFoot by remember { mutableFloatStateOf(foot) }
        // While searching, the match on show is what stays in view, whatever the keyboard does.
        LaunchedEffect(foundRow, foot) { foundRow?.let { listState.scrollToItem(it) } }
        LaunchedEffect(rows, foot) {
            if (shownRows == 0 && rows > 0) {
                // Straight there: gliding down a year of messages is a wait, not a transition.
                listState.scrollToItem(openingRow(messages, openAt ?: firstUnread, rows))
                shownRows = rows
            } else if (rows != shownRows) {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                val own = scheduled.isNotEmpty() || messages.lastOrNull()?.incoming == false
                if (rows > shownRows && followsNewRow(lastVisible, shownRows, own)) listState.animateScrollToItem(rows - 1)
                shownRows = rows
            } else if (foot > shownFoot && !searching) listState.scrollBy(foot - shownFoot)
            shownFoot = foot
        }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(maxRevealPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { settle?.cancel() },
                        onDragEnd = { settleBack() },
                        onDragCancel = { settleBack() }
                    ) { change, dragAmount ->
                        change.consume()
                        // Clamped to the left: pulling right only ever closes a reveal that
                        // is already open, it never opens one on the other side.
                        reveal = (reveal + dragAmount).coerceIn(-maxRevealPx, 0f)
                    }
                }
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding.clearOfBars(top = 10.dp, bottom = 10.dp)
            ) {
                itemsIndexed(messages, key = { _, m -> m.id }) { i, msg ->
                    val prev = messages.getOrNull(i - 1)
                    val next = messages.getOrNull(i + 1)
                    val day = Format.startOfDay(msg.timestamp)
                    val newDay = prev == null || Format.startOfDay(prev.timestamp) != day
                    val firstOfGroup = newDay || prev.incoming != msg.incoming
                    val lastOfGroup = next == null || next.incoming != msg.incoming ||
                        Format.startOfDay(next.timestamp) != day
                    // One item, not two: the thread is scrolled to by a message's index.
                    Column(Modifier.animateItem()) {
                        if (newDay) DayPill(msg.timestamp)
                        if (msg.id == firstUnread) NewMessagesLine()
                        MessageBubble(
                            msg = msg,
                            textSp = look.messageSp,
                            reactions = thread.on[msg.id],
                            firstOfGroup = firstOfGroup,
                            lastOfGroup = lastOfGroup,
                            selected = msg.id in selection || i == foundRow,
                            selectionActive = selecting,
                            revealPx = { reveal },
                            maxRevealPx = maxRevealPx,
                            // A plain tap does nothing to an ordinary bubble. On one that didn't
                            // go, it is the retry — the bubble says so underneath itself.
                            onTap = {
                                if (selecting) toggleSelected(msg)
                                else if (msg.canResend) resend(msg)
                            },
                            onLongPress = { if (selecting) toggleSelected(msg) else actionsFor = msg },
                            onCopyToken = { token ->
                                copy(token.text, token.label, "${token.label} copied")
                            },
                            onCopyBody = { copy(msg.body, "Message", "Message copied") }
                        )
                    }
                }
                // Under everything said so far, which is where they will land.
                items(scheduled, key = { "scheduled:" + it.id }) { waiting ->
                    ScheduledBubble(
                        waiting, onClick = { if (!selecting) scheduledActions = waiting },
                        modifier = Modifier.animateItem()
                    )
                }
            }
            val farFromEnd by remember(rows) {
                derivedStateOf { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: rows) < rows - 3 }
            }
            if (farFromEnd) ToNewestButton(
                onClick = { scope.launch { listState.scrollToItem(rows - 1) } },
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = padding.calculateBottomPadding() + 8.dp)
            )
        }
    }

    if (scheduling) ScheduleDialog(
        onPick = { at ->
            scheduling = false
            if (onSchedule(draft.trim(), at)) {
                field = TextFieldValue()
                saveDraft("")
            }
        },
        onDismiss = { scheduling = false }
    )

    // Looked up again rather than held: the clock can send one while its sheet is open, and
    // the sheet must not go on offering to.
    scheduledActions?.let { open -> scheduled.firstOrNull { it.id == open.id } }?.let { waiting ->
        ScheduledActions(
            waiting,
            onSendNow = { scheduledActions = null; onSendScheduled(waiting) },
            onChangeTime = { scheduledActions = null; rescheduling = waiting },
            onEdit = if (draft.isNotBlank()) null else ({
                scheduledActions = null
                // The composer has it on disk before the queue lets go of it.
                field = TextFieldValue(waiting.body, TextRange(waiting.body.length))
                saveDraft(waiting.body)
                onCancelScheduled(waiting)
            }),
            onCancelSend = { scheduledActions = null; onCancelScheduled(waiting) },
            onDismiss = { scheduledActions = null }
        )
    }
    rescheduling?.let { open -> scheduled.firstOrNull { it.id == open.id } }?.let { waiting ->
        ScheduleDialog(
            onPick = { at -> rescheduling = null; onReschedule(waiting, at) },
            onDismiss = { rescheduling = null }
        )
    }

    if (confirmBlock) {
        BlockDialog(
            name = title,
            onConfirm = { confirmBlock = false; onBlock() },
            onDismiss = { confirmBlock = false }
        )
    }

    if (confirmDeleteChat) {
        DeleteConversationDialog(
            name = title,
            onConfirm = { confirmDeleteChat = false; onDeleteConversation() },
            onDismiss = { confirmDeleteChat = false }
        )
    }

    // Long-press action sheet: copy the message, copy just a code or link out of it,
    // start a multi-message selection, or delete.
    actionsFor?.let { msg ->
        val tokens = remember(msg.body) { Linkify.tokens(msg.body) }
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = {
                Text(
                    "Message · " + Format.stamp(msg.timestamp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // Only where a text can go: a bank's name has no number to send one to.
                    if (msg.incoming && conversation?.channel == Channel.SMS && canReply) {
                        ReactionPicker(thread.on[msg.id]?.yours) { tapback, remove ->
                            onReact(reactionText(tapback, msg.body, remove))
                            actionsFor = null
                        }
                        HorizontalDivider(color = Divider)
                    }
                    if (msg.canResend) {
                        SheetItem(stringResource(R.string.msg_resend), Accent) {
                            resend(msg)
                            actionsFor = null
                        }
                        HorizontalDivider(color = Divider)
                    }
                    SheetItem("Copy message") {
                        copy(msg.body, "Message", "Message copied")
                        actionsFor = null
                    }
                    // Distinct codes, links and numbers get their own row, so the copy is
                    // reachable without the double-tap for anyone who hasn't found it.
                    tokens.distinctBy { it.text }.take(3).forEach { token ->
                        HorizontalDivider(color = Divider)
                        SheetItem("Copy ${token.label.lowercase()} · ${token.text.take(28)}") {
                            copy(token.text, token.label, "${token.label} copied")
                            actionsFor = null
                        }
                    }
                    HorizontalDivider(color = Divider)
                    SheetItem(stringResource(if (msg.starred) R.string.unstar_message else R.string.star_message)) {
                        onStar(setOf(msg.id), !msg.starred)
                        actionsFor = null
                    }
                    HorizontalDivider(color = Divider)
                    SheetItem(stringResource(R.string.forward_message)) {
                        onForward(msg.body)
                        actionsFor = null
                    }
                    HorizontalDivider(color = Divider)
                    SheetItem(stringResource(R.string.details_title)) {
                        detailsFor = msg
                        actionsFor = null
                    }
                    HorizontalDivider(color = Divider)
                    SheetItem("Select messages") {
                        selection = setOf(msg.id)
                        actionsFor = null
                    }
                    HorizontalDivider(color = Divider)
                    SheetItem(stringResource(R.string.delete_message), DangerRed) {
                        pendingDelete = setOf(msg.id)
                        actionsFor = null
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { actionsFor = null }) { Text("Cancel") } }
        )
    }

    if (naming && conversation != null) NameContactDialog(
        number = conversation.title,
        onSave = { ContactStore.upsert(it, conversation.title); naming = false },
        onDismiss = { naming = false }
    )
    if (exporting) AlertDialog(
        onDismissRequest = { exporting = false },
        title = { Text(stringResource(R.string.export_text)) },
        text = { Text(stringResource(R.string.export_text_warning)) },
        confirmButton = {
            TextButton(onClick = { exporting = false; onExport() }) { Text(stringResource(R.string.export_text_go)) }
        },
        dismissButton = { TextButton(onClick = { exporting = false }) { Text(stringResource(R.string.action_cancel)) } }
    )

    detailsFor?.let { MessageDetailsDialog(it) { detailsFor = null } }

    pendingDelete?.let { ids ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(pluralStringResource(R.plurals.delete_messages_title, ids.size, ids.size)) },
            text = { Text(pluralStringResource(R.plurals.delete_messages_body, ids.size, Trash.KEEP_DAYS)) },
            confirmButton = {
                TextButton(onClick = {
                    // Its reactions go with it. Left behind, they would turn back into texts
                    // about something that is no longer there.
                    onDeleteMessages(ids + ids.flatMap { thread.on[it]?.texts.orEmpty() })
                    pendingDelete = null
                    selection = emptySet()
                }) {
                    Text(stringResource(R.string.delete_action), color = DangerRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

/**
 * How much room is left, and how many messages this will actually be sent as.
 *
 * Stays out of the way until it matters — a short reply needs no counter — and appears once
 * the message is close to a boundary or has already crossed one. The part count is the point:
 * a text is billed per part, and a single emoji drops the allowance from 160 characters to 70,
 * which can quietly turn one message into three. When that happens the counter says so, since
 * "Unicode" is the only explanation for a message splitting far earlier than it looks like it
 * should.
 */
@Composable
private fun SegmentCounter(draft: String) {
    val measure = remember(draft) { SmsLength.of(draft) }
    // Quiet until the message is either near the end of a part or already past one.
    if (measure.parts == 1 && measure.remaining > 25) return

    val multipart = measure.parts > 1
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Text(
            buildString {
                append("${measure.remaining} left")
                if (multipart) append(" · ${measure.parts} messages")
                if (measure.unicode && multipart) append(" · Unicode")
            },
            fontSize = 11.sp,
            color = if (multipart) DangerRed else SecondaryText
        )
    }
}

/** One tappable row of the long-press sheet, matching the inbox's action sheet. */
@Composable
internal fun SheetItem(text: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 16.sp,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)
    )
}

/** The day a run of messages happened on. The bubbles underneath only say the time. */
@Composable
private fun DayPill(timestamp: Long) {
    if (timestamp <= 0) return
    val now = System.currentTimeMillis()
    val label = when (Format.daysAgo(timestamp, now)) {
        0 -> stringResource(R.string.day_today)
        1 -> stringResource(R.string.day_yesterday)
        else -> Format.longDay(timestamp, now)
    }
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Text(
            label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = SecondaryText,
            modifier = Modifier.glass(CircleShape).padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MessageBubble(
    msg: Message,
    textSp: Int,
    reactions: Reactions?,
    firstOfGroup: Boolean,
    lastOfGroup: Boolean,
    selected: Boolean,
    selectionActive: Boolean,
    revealPx: () -> Float,
    maxRevealPx: Float,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onCopyToken: (TextToken) -> Unit,
    onCopyBody: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOut = !msg.incoming
    val textColor = if (isOut) OnAccent else MaterialTheme.colorScheme.onSurfaceVariant

    // Round on all corners; only the last bubble of a run grows a tail on the
    // sender's side. Stacked bubbles then read as one calm unit.
    val tail = 6.dp
    val r = 20.dp
    val shape = RoundedCornerShape(
        topStart = r, topEnd = r,
        bottomStart = if (!isOut && lastOfGroup) tail else r,
        bottomEnd = if (isOut && lastOfGroup) tail else r
    )

    // Codes, links and numbers are underlined so it's visible there's something to grab,
    // and hit-tested against the laid-out text so a double tap copies only that run.
    val tokens = remember(msg.body) { Linkify.tokens(msg.body) }
    val linkColor = if (isOut) OnAccent else Accent
    val body = remember(msg.body, tokens, linkColor) { highlight(msg.body, tokens, linkColor) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val optionsLabel = stringResource(R.string.message_options)
    val copyLabel = stringResource(R.string.copy_token)

    Box(
        modifier.fillMaxWidth()
            .background(if (selected) Accent.copy(alpha = 0.12f) else Color.Transparent)
    ) {
        Column(
            Modifier.fillMaxWidth()
                .graphicsLayer { translationX = revealPx() }
                .padding(start = 12.dp, end = 12.dp, top = if (firstOfGroup) 10.dp else 2.dp),
            horizontalAlignment = if (isOut) Alignment.End else Alignment.Start
        ) {
            // The badge hangs off the corner nearer the middle of the thread, half over the edge.
            val badge = reactions?.takeIf { it.theirs != null || it.yours != null }
            Box(
                Modifier.padding(bottom = if (badge != null) 13.dp else 0.dp),
                contentAlignment = if (isOut) Alignment.TopEnd else Alignment.TopStart
            ) {
                Box(
                    Modifier.widthIn(max = 300.dp)
                        .then(
                            if (isOut) Modifier.clip(shape).background(surfaceBrush(SentFill))
                            else Modifier.glass(shape, solid = MaterialTheme.colorScheme.surfaceVariant)
                        )
                        .pointerInput(tokens, selectionActive) {
                            detectTapGestures(
                                onTap = { onTap() },
                                onLongPress = { onLongPress() },
                                // Left out while selecting, so a tap that toggles a message
                                // isn't held back waiting to see if a second one follows.
                                onDoubleTap = if (selectionActive) null else { position ->
                                    val token = tokenAt(
                                        layout, position, tokens,
                                        BubblePadH.toPx(), BubblePadV.toPx()
                                    )
                                    if (token != null) onCopyToken(token) else onCopyBody()
                                }
                            )
                        }
                        // The gestures above are invisible to TalkBack, and its own double tap is
                        // the one that was meant to copy a code. Everything they do is offered
                        // here by name instead.
                        .semantics(mergeDescendants = true) {
                            onLongClick(optionsLabel) { onLongPress(); true }
                            if (msg.canResend || selectionActive) onClick { onTap(); true }
                            this.selected = selected
                            customActions = tokens.distinctBy { it.text }.map { token ->
                                CustomAccessibilityAction(
                                    copyLabel.format(token.label.lowercase(), token.text)
                                ) { onCopyToken(token); true }
                            }
                        }
                        .padding(horizontal = BubblePadH, vertical = BubblePadV)
                ) {
                    Text(
                        body,
                        fontSize = textSp.sp,
                        lineHeight = MessageLineHeight,
                        color = textColor,
                        onTextLayout = { layout = it }
                    )
                }
                if (badge != null) ReactionBadge(
                    badge,
                    Modifier.align(if (isOut) Alignment.BottomStart else Alignment.BottomEnd)
                        .offset(x = if (isOut) (-6).dp else 6.dp, y = 13.dp)
                )
            }
            // Time + delivery state only on the trailing bubble of a group, to avoid clutter.
            if (lastOfGroup || msg.starred) Row(verticalAlignment = Alignment.CenterVertically) {
                if (msg.starred) Icon(
                    Icons.Filled.Star, stringResource(R.string.starred_label),
                    tint = Accent, modifier = Modifier.padding(start = 6.dp).size(13.dp)
                )
                val status = if (isOut) when (msg.status) {
                    MsgStatus.SENDING -> stringResource(R.string.msg_status_sending)
                    MsgStatus.SENT -> stringResource(R.string.msg_status_sent)
                    MsgStatus.DELIVERED -> stringResource(R.string.msg_status_delivered)
                    MsgStatus.FAILED -> stringResource(R.string.msg_status_failed)
                    MsgStatus.NONE -> null
                } else null
                val time = Format.fullTime(msg.timestamp)
                Text(
                    if (status == null) time
                    else stringResource(R.string.msg_time_with_status, time, status),
                    fontSize = 11.sp,
                    color = if (msg.status == MsgStatus.FAILED) DangerRed else SecondaryText,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
            // The retry is a plain tap on the bubble, which is invisible unless it is named.
            // Only under the failed message itself, so it can't be mistaken for a live one.
            if (msg.canResend) {
                Text(
                    stringResource(R.string.msg_resend_hint),
                    fontSize = 11.sp,
                    color = Accent,
                    modifier = Modifier.padding(horizontal = 6.dp).padding(bottom = 3.dp)
                )
            }
        }
        TimeGutter(msg.timestamp, revealPx, maxRevealPx)
    }
}

/**
 * The timestamp parked just off the right edge of the thread. Dragging the conversation
 * right-to-left walks it into the gap that opens, and it fades back out as the thread
 * settles. Driven entirely inside [graphicsLayer] so a drag never costs a recomposition
 * of the list.
 */
@Composable
private fun BoxScope.TimeGutter(timestamp: Long, revealPx: () -> Float, maxRevealPx: Float) {
    val label = Format.stamp(timestamp)
    if (label.isEmpty()) return

    Text(
        label,
        fontSize = 11.sp,
        color = SecondaryText,
        maxLines = 1,
        modifier = Modifier.align(Alignment.CenterEnd)
            .padding(horizontal = 10.dp)
            .graphicsLayer {
                val offset = revealPx()
                translationX = offset + maxRevealPx
                alpha = (-offset / maxRevealPx).coerceIn(0f, 1f)
            }
    )
}

/** Underlines the copyable runs of a message body without disturbing the rest of the text. */
private fun highlight(text: String, tokens: List<TextToken>, color: Color): AnnotatedString {
    if (tokens.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        tokens.forEach { token ->
            addStyle(
                SpanStyle(
                    color = color,
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline
                ),
                token.range.first,
                token.range.last + 1
            )
        }
    }
}

/**
 * Which copyable run — if any — sits under a tap at [position] in bubble-local coordinates.
 * The bubble's padding is subtracted to reach text coordinates, and the tap is rejected if it
 * landed off the end of the line, since offset lookup otherwise snaps to the nearest character
 * and would copy a token the user never touched.
 */
private fun tokenAt(
    layout: TextLayoutResult?,
    position: Offset,
    tokens: List<TextToken>,
    padX: Float,
    padY: Float
): TextToken? {
    if (tokens.isEmpty()) return null
    val result = layout ?: return null
    val point = Offset(position.x - padX, position.y - padY)
    if (point.x < 0f || point.y < 0f || point.y > result.size.height) return null

    val line = result.getLineForVerticalPosition(point.y)
    if (point.x < result.getLineLeft(line) - 8f || point.x > result.getLineRight(line) + 8f) return null

    // A tap lands between two characters, so either side of the boundary counts as a hit —
    // which also makes the last character of a run comfortably tappable.
    val offset = result.getOffsetForPosition(point)
    return tokens.firstOrNull { offset in it.range || offset - 1 in it.range }
}
