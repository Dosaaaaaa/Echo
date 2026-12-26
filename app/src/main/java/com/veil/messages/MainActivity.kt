package com.veil.messages

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.veil.messages.data.Appearance
import com.veil.messages.data.Archived
import com.veil.messages.data.Transcript
import com.veil.messages.ui.StarredScreen
import com.veil.messages.data.Backup
import com.veil.messages.data.BackupError
import com.veil.messages.data.BackupPayload
import com.veil.messages.data.BlockedBy
import com.veil.messages.data.Blocklist
import com.veil.messages.data.Channel
import com.veil.messages.data.Drafts
import com.veil.messages.data.Folders
import com.veil.messages.data.MessageStore
import com.veil.messages.data.MsgStatus
import com.veil.messages.data.Muted
import com.veil.messages.data.PhoneNumbers
import com.veil.messages.data.Pins
import com.veil.messages.data.Restore
import com.veil.messages.data.Retention
import com.veil.messages.data.Scheduled
import com.veil.messages.data.ScheduledMessage
import com.veil.messages.data.AutoBackup
import com.veil.messages.data.SecureStore
import com.veil.messages.data.Trash
import com.veil.messages.data.keepsDraft
import com.veil.messages.debug.DebugTools
import com.veil.messages.lock.BiometricKey
import com.veil.messages.lock.LockState
import com.veil.messages.sms.SmsImporter
import com.veil.messages.sms.Scheduler
import com.veil.messages.sms.SmsSender
import com.veil.messages.ui.AutoBackupSetup
import com.veil.messages.ui.ChatScreen
import com.veil.messages.ui.ContactsScreen
import com.veil.messages.ui.ConversationListScreen
import com.veil.messages.ui.LockScreen
import com.veil.messages.ui.NewMessageDraft
import com.veil.messages.ui.NewMessageScreen
import com.veil.messages.ui.NoKeyboardLearning
import com.veil.messages.ui.PermissionScreen
import com.veil.messages.ui.RecentlyDeletedScreen
import com.veil.messages.ui.RestoreConfirmDialog
import com.veil.messages.ui.RestorePassphraseDialog
import com.veil.messages.ui.RetentionDialog
import com.veil.messages.ui.SettingsScreen
import com.veil.messages.ui.SpamScreen
import com.veil.messages.ui.WelcomeBackDialog
import com.veil.messages.ui.theme.VeilTheme
import com.veil.messages.util.BackupFolder
import com.veil.messages.util.ComposeIntent
import com.veil.messages.util.Contacts
import com.veil.messages.util.DefaultSms
import com.veil.messages.util.Notifications
import com.veil.messages.util.SystemBlocklist
import com.veil.messages.util.VaultApp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val IMPORTED_FLAG = "sms_imported_v1"
private const val DEFAULT_PROMPTED_FLAG = "default_sms_prompted_v1"
private const val OPTIONAL_PERMS_FLAG = "optional_perms_asked_v1"
private const val WELCOMED_FLAG = "welcomed_v1"
private const val AUTO_BACKUP_OFFERED_FLAG = "auto_backup_offered_v1"

/** What Echo cannot work without. */
private val SMS_PERMS = arrayOf(
    Manifest.permission.RECEIVE_SMS,
    Manifest.permission.SEND_SMS
)

/** What it asks for the first time: reading as well, for the import, and then given back. */
private val FIRST_PERMS = SMS_PERMS + Manifest.permission.READ_SMS

private sealed interface Screen {
    /** The inbox. Named Inbox, not List, so it cannot shadow kotlin.collections.List. */
    data object Inbox : Screen
    /**
     * Not a data class: opening a conversation again is a new visit to it. Tapping its notification
     * while it is already up has to start at the text that was tapped, not where it was left.
     */
    class Chat(val id: String, val at: String? = null) : Screen
    data object Starred : Screen
    /**
     * Not a data class either. Two messages begun by the same link are two messages, and while they
     * were equal the second went on the stack with the first still showing.
     */
    class NewMessage(
        val addresses: List<String> = emptyList(),
        val body: String? = null
    ) : Screen {
        /**
         * What has been typed so far. On the entry because the entry outlives the screen: the
         * lock gate takes the screen away and leaves the back stack alone — see
         * [NewMessageDraft]. Made with the entry, so every New Message screen starts from its
         * own prefill rather than from whatever was typed into the last one.
         */
        val draft = NewMessageDraft(addresses, body)
    }
    data object Settings : Screen
    data object Contacts : Screen
    data object Spam : Screen
    data object RecentlyDeleted : Screen
}

class MainActivity : FragmentActivity() {

    /**
     * A compose target handed to us by another app — a tapped `sms:` link, or text shared to
     * Echo. Held as state rather than acted on immediately because the locker and the
     * permission gate both sit in front of the composer; this waits until they are past.
     */
    private val pendingCompose = mutableStateOf<ComposeIntent.Target?>(null)

    /** The conversation whose notification was tapped, until the back stack has it. */
    private val pendingThread = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SecureStore.init(this)
        MessageStore.load()

        // Privacy: block screenshots and hide contents in the recent-apps preview,
        // matching Vault's posture. Release builds only — see DebugTools.
        if (DebugTools.BLOCKS_SCREENSHOTS) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }

        // Android repeats the last intent when it brings back an Echo it had closed, and when Echo is
        // opened from the recent apps. The link or the notification in it was answered at the time: an
        // old `sms:` link used to open New Message again, on top of whatever had been asked for since.
        val repeated = savedInstanceState != null ||
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!repeated) {
            pendingCompose.value = composeTargetFrom(intent)
            pendingThread.value = threadFrom(intent)
        }

        // Before setContent, so the first frame is already laid out under the bars.
        drawUnderBars(dark = Appearance.look.value.isDark(isNight(resources.configuration)))

        setContent {
            val look by Appearance.look.collectAsState()
            val dark = look.isDark(isSystemInDarkTheme())
            // uiMode is in configChanges, so switching the phone to dark mode recomposes this
            // without recreating the activity, and the bars would keep their daytime icons.
            // Keyed on the value VeilTheme is given rather than read from the system, so the
            // light/dark setting carries the bars with it.
            DisposableEffect(dark) {
                drawUnderBars(dark)
                onDispose {}
            }
            VeilTheme(darkTheme = dark) {
                // Wraps every text field in the app, so the keyboard is told not to learn
                // from anything typed into Echo.
                NoKeyboardLearning {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AppRoot(activity = this, pendingCompose = pendingCompose, pendingThread = pendingThread)
                    }
                }
            }
        }
    }

    /**
     * The activity is usually already running when a `sms:` link or a notification is tapped, so
     * the intent arrives here rather than at [onCreate]. Without this the tap would simply bring
     * Echo forward as it was and drop the number.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        composeTargetFrom(intent)?.let { pendingCompose.value = it }
        threadFrom(intent)?.let { pendingThread.value = it }
    }
}

/** Reads a launching intent into a compose target, or null if it carried nothing usable. */
private fun composeTargetFrom(intent: Intent?): ComposeIntent.Target? {
    if (intent == null) return null
    return ComposeIntent.parse(intent.dataString, intent.getStringExtra(Intent.EXTRA_TEXT))
}

/** The conversation a tapped notification is about, or null if that is not what opened Echo. */
private fun threadFrom(intent: Intent): String? = intent.getStringExtra(Notifications.EXTRA_ADDRESS)
    ?.let { MessageStore.conversationId(Channel.SMS, it) }

@Composable
private fun AppRoot(
    activity: FragmentActivity,
    pendingCompose: MutableState<ComposeIntent.Target?>,
    pendingThread: MutableState<String?>
) {
    val locked by LockState.locked.collectAsState()
    val conversations by MessageStore.conversations.collectAsState()
    val recentlyDeleted by Trash.items.collectAsState()
    // Spam is worked out from the threads and both blocklists rather than stored (see
    // Folders). The phone's own list is only readable while Echo holds the SMS role.
    val echoBlocked by Blocklist.blocked.collectAsState()
    val phoneBlocked by SystemBlocklist.keys.collectAsState()
    val archivedIds by Archived.keys.collectAsState()
    var inArchive by remember { mutableStateOf(false) }
    val mutedKeys by Muted.keys.collectAsState()
    val folders = remember(conversations, echoBlocked, phoneBlocked, archivedIds) {
        Folders.of(conversations, echoBlocked + phoneBlocked, archivedIds)
    }

    val scope = rememberCoroutineScope()

    // A real back stack, so the system back gesture walks back through the app instead of
    // dropping the user out of it. The inbox is the root and is never popped.
    val backStack = remember { mutableStateListOf<Screen>(Screen.Inbox) }
    val screen = backStack.last()
    fun push(s: Screen) { backStack.add(s) }
    fun pop() { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }
    /** Swaps the current screen for [s] — the one we came from stays the back target. */
    fun replaceTop(s: Screen) { backStack[backStack.lastIndex] = s }

    // One snackbar for the inbox, a thread and Spam, because deleting a thread from inside it
    // leaves the screen that would have offered the undo.
    val snackbar = remember { SnackbarHostState() }
    // The offer goes when Echo locks. It would otherwise be waiting behind the passcode for
    // whoever unlocks next, about something they may not have done.
    LaunchedEffect(locked) { if (locked) snackbar.currentSnackbarData?.dismiss() }

    fun restoreDeleted(id: String) {
        val thread = Trash.items.value.firstOrNull { it.id == id }?.conversation?.id
        if (Trash.restore(id)) {
            Notifications.refreshSummary(activity)
            if (thread != null && Retention.keepAfterRestore(thread))
                Toast.makeText(activity, R.string.retention_kept_after_restore, Toast.LENGTH_LONG).show()
        } else Toast.makeText(activity, R.string.restore_deleted_failed, Toast.LENGTH_LONG).show()
    }

    /** Applies a choice just made, and says what it took: nothing else on screen would. */
    fun applyRetention(after: () -> Unit = {}) {
        scope.launch {
            val gone = withContext(Dispatchers.IO) { Retention.sweep() }
            Notifications.refreshSummary(activity)
            if (gone > 0) Toast.makeText(
                activity, activity.resources.getQuantityString(R.plurals.retention_swept, gone, gone), Toast.LENGTH_LONG
            ).show()
            after()
        }
    }

    /** Says what was just done, and takes it back if asked to within ten seconds. */
    fun offerUndo(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            // Long is ten seconds. Missing it costs nothing: whatever was done can also be
            // undone from the folder it went to.
            val answer = snackbar.showSnackbar(
                message, activity.getString(R.string.action_undo), duration = SnackbarDuration.Long
            )
            if (answer == SnackbarResult.ActionPerformed) undo()
        }
    }

    /** Deletes a thread, or [messageIds] out of it, and offers it back for ten seconds. */
    fun delete(id: String, messageIds: Set<String>? = null) {
        val deleted = Trash.delete(id, messageIds)
        if (deleted == null) {
            Toast.makeText(activity, R.string.delete_failed, Toast.LENGTH_LONG).show()
            return
        }
        // After the delete, so the summary is counted against a store that no longer holds the
        // thread. A thread that is staying keeps its draft and its notification.
        var cancelled = emptyList<ScheduledMessage>()
        if (MessageStore.conversation(id) == null) {
            Drafts.clear(id)
            // Left waiting, these would bring the conversation back by writing to it.
            cancelled = Scheduled.removeThread(id)
            Scheduler.arm(activity)
            Notifications.clearThread(activity, deleted.conversation.title)
        }
        val count = deleted.conversation.messages.size
        val message = if (messageIds == null) activity.getString(R.string.deleted_conversation)
        else activity.resources.getQuantityString(R.plurals.deleted_messages, count, count)
        val said = if (cancelled.isEmpty()) message else message + ". " +
            activity.resources.getQuantityString(R.plurals.scheduled_cancelled, cancelled.size, cancelled.size)
        offerUndo(said) {
            restoreDeleted(deleted.id)
            if (MessageStore.conversation(id) != null) {
                cancelled.forEach { Scheduled.add(it) }
                Scheduler.arm(activity)
            }
        }
    }

    /** Keeps [message] for its time, and says so if the phone would not store it. */
    fun schedule(message: ScheduledMessage): Boolean {
        val kept = Scheduled.add(message)
        if (kept) Scheduler.arm(activity)
        else Toast.makeText(activity, R.string.schedule_failed, Toast.LENGTH_LONG).show()
        return kept
    }

    fun unarchive(id: String) {
        Archived.unarchive(id)
        Notifications.refreshSummary(activity)
    }

    // Both take the thread's own notification down, and the summary depends on it: it does not
    // count these threads, so one left standing would go when the summary did.
    fun archive(id: String) {
        Archived.archive(id)
        MessageStore.conversation(id)?.let { Notifications.clearThread(activity, it.title) }
        offerUndo(activity.getString(R.string.archived_conversation)) { unarchive(id) }
    }

    fun toggleMute(address: String) {
        if (Muted.isMuted(address)) {
            Muted.unmute(address)
            Notifications.refreshSummary(activity)
        } else {
            Muted.mute(address)
            Notifications.clearThread(activity, address)
        }
    }

    // A notification still standing for a number just blocked would go on announcing it.
    fun block(address: String) {
        Blocklist.block(address)
        Notifications.clearThread(activity, address)
    }

    // The thread comes back to the inbox with whatever it holds unread, and the shade counts
    // the inbox.
    fun unblock(address: String) {
        Blocklist.unblock(address)
        Notifications.refreshSummary(activity)
    }

    var rekeying by remember { mutableStateOf(false) }

    var smsGranted by remember { mutableStateOf(hasSmsPerms(activity)) }
    var asked by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        asked = true
        smsGranted = hasSmsPerms(activity)
    }

    // Importing by hand. Reading old texts was given back after the first import, so this asks for
    // it again, and gives it back again.
    fun importTexts() {
        scope.launch {
            val n = SmsImporter.importExisting(activity)
            if (n != null) SmsImporter.handBack(activity)
            Toast.makeText(
                activity,
                if (n == null) activity.getString(R.string.import_failed)
                else activity.resources.getQuantityString(R.plurals.import_done, n, n),
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    val readSmsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) importTexts()
        else Toast.makeText(activity, R.string.import_not_allowed, Toast.LENGTH_LONG).show()
    }
    var isDefaultSms by remember { mutableStateOf(DefaultSms.isDefault(activity)) }
    val defaultSmsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { isDefaultSms = DefaultSms.isDefault(activity) }

    fun requestDefaultSms() {
        DefaultSms.requestIntent(activity)?.let {
            LockState.beginTrustedExcursion()
            defaultSmsLauncher.launch(it)
        }
    }

    // Optional, non-blocking permissions: contacts (names) + notifications.
    val optionalPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { Contacts.clearCache() }

    // --- Encrypted backup export ---
    // The passphrase is asked for before the file picker opens — the user should know what
    // they are committing to before choosing where it lands — so it waits here across the
    // activity result, and is dropped the moment the write finishes or the picker is
    // cancelled. ACTION_CREATE_DOCUMENT needs no storage permission: the user picks the
    // file and Echo is handed a write URI for that one file.
    var pendingPassphrase by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val passphrase = pendingPassphrase
        pendingPassphrase = null
        if (uri != null && passphrase != null) {
            scope.launch {
                // 210 000 PBKDF2 rounds plus the whole archive as JSON — never on the main thread.
                val message = withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = Backup.snapshot(appVersion(activity))
                        val bytes = Backup.encode(payload, passphrase)
                        val stream = activity.contentResolver.openOutputStream(uri)
                            ?: error("Couldn't open that file for writing.")
                        stream.use { it.write(bytes) }
                        "Backed up ${payload.messageCount} message(s) and " +
                            "${payload.contacts.size} contact(s)"
                    }.getOrElse { e ->
                        // BackupError already says something true and specific; anything
                        // else is an I/O problem with the file the user chose.
                        if (e is BackupError) e.message ?: "Backup failed."
                        else "Backup failed: ${e.message ?: "unknown error"}"
                    }
                }
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    // One conversation as plain text. Only its id waits for the file picker, and the thread is read
    // when the answer comes: if Echo locked in between, there is nothing here to write.
    var exportingThread by remember { mutableStateOf<String?>(null) }
    val transcriptLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val thread = exportingThread?.let { MessageStore.conversation(it) }
        exportingThread = null
        if (uri != null) scope.launch {
            val saved = thread != null && withContext(Dispatchers.IO) {
                runCatching {
                    val text = Transcript.of(
                        thread, Contacts.nameFor(activity, thread.title), activity.getString(R.string.notification_you)
                    )
                    (activity.contentResolver.openOutputStream(uri) ?: error("no stream"))
                        .use { it.write(text.toByteArray()) }
                }.isSuccess
            }
            Toast.makeText(
                activity, if (saved) R.string.export_text_done else R.string.export_text_failed, Toast.LENGTH_LONG
            ).show()
        }
    }

    // --- Encrypted backup restore ---
    // Three steps, deliberately in this order: pick the file, then the passphrase, then a
    // confirmation showing what the file holds. The header is readable without the
    // passphrase, so a wrong or unreadable file is rejected before anyone types a long
    // secret — and the summary is the last chance to notice it's the wrong backup, since
    // restoring is the one write in Echo with no undo behind it.
    var restoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    var restorePayload by remember { mutableStateOf<BackupPayload?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var restoreBusy by remember { mutableStateOf(false) }
    // Kept until the restore is confirmed, so an automatic backup can carry on under it.
    var restorePassphrase by remember { mutableStateOf<String?>(null) }
    // Confirmed, and being written. With the two above: from the file being opened to the last of it.
    var restoring by remember { mutableStateOf(false) }
    val restoreUnderWay = restoring || restoreBytes != null || restorePayload != null

    // "Used Echo before?", and then the offer to back up. Up here so that locking keeps them.
    var welcoming by remember { mutableStateOf(false) }
    var offeringBackup by remember { mutableStateOf(false) }

    fun backUpNow() {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { AutoBackup.run(activity) }
            Toast.makeText(
                activity,
                when (outcome) {
                    AutoBackup.Outcome.SAVED ->
                        activity.getString(R.string.auto_backup_saved, BackupFolder.path(activity))
                    AutoBackup.Outcome.UNCHANGED -> activity.getString(R.string.auto_backup_unchanged)
                    else -> activity.getString(R.string.auto_backup_not_saved)
                },
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun turnOnAutoBackup(passphrase: String, every: Long? = null) {
        Toast.makeText(activity, R.string.auto_backup_working, Toast.LENGTH_SHORT).show()
        scope.launch {
            withContext(Dispatchers.IO) { AutoBackup.turnOn(activity, passphrase, every) }
            SecureStore.putString(AUTO_BACKUP_OFFERED_FLAG, "1")
            backUpNow()
        }
    }

    fun endRestore() {
        restoreBytes = null; restorePayload = null; restoreError = null; restoreBusy = false
        restorePassphrase = null
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        remember { BackupFolder.Pick() }
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("Couldn't open that file.")
                    }
                }
                bytes.onSuccess { data ->
                    val header = Backup.peek(data)
                    when {
                        header == null ->
                            Toast.makeText(activity, "That file isn't an Echo backup.", Toast.LENGTH_LONG).show()
                        !header.readable ->
                            Toast.makeText(
                                activity,
                                "That backup was written by a newer version of Echo (format " +
                                    "${header.version}, this build reads ${Backup.VERSION}). " +
                                    "Update Echo and try again.",
                                Toast.LENGTH_LONG
                            ).show()
                        else -> restoreBytes = data
                    }
                }.onFailure {
                    Toast.makeText(
                        activity, "Couldn't read that file: ${it.message ?: "unknown error"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // Re-check whenever the user returns (e.g. after granting in system Settings).
    var returns by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                smsGranted = hasSmsPerms(activity)
                isDefaultSms = DefaultSms.isDefault(activity)
                returns++
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    // Asked again on every return, since Vault can be installed or removed in between.
    val vault = remember(returns) { VaultApp.intent(activity) }

    val hasPin = LockState.hasPin()

    // Arming the biometric copy of the archive key needs the archive open, so it happens
    // here rather than inside the locker — and only where the phone can actually offer
    // biometrics, since asking the Keystore for a key nobody can authenticate against just
    // throws. Re-armed on every unlock, which is also how a key destroyed by a new
    // fingerprint enrollment quietly repairs itself.
    LaunchedEffect(locked) {
        if (!locked && hasPin && biometricAvailable(activity)) {
            withContext(Dispatchers.IO) { BiometricKey.arm() }
        }
    }

    // A fingerprint enrolled in the phone's settings destroys the key behind the button, and
    // only the Keystore knows. Asked whenever Echo locks or comes back to the front, so that the
    // button is gone before anyone presses it rather than doing nothing when they do.
    var fingerprintWorks by remember { mutableStateOf(true) }
    LaunchedEffect(locked, returns) {
        if (locked && hasPin) {
            fingerprintWorks = withContext(Dispatchers.IO) { BiometricKey.stillWorks() }
        }
    }

    // Texts that arrived while the phone was locked are filed on the way in, so the shade's
    // summary is counting a store that only just gained them. The phone's blocklist is read off
    // the main thread and can land after the unlock, taking a thread out of that count.
    LaunchedEffect(locked, phoneBlocked) { if (!locked) Notifications.refreshSummary(activity) }

    // Old messages go when Echo is opened: only then can it read how old they are. Not from a
    // thread that is open, where they would vanish from under whoever is reading them.
    LaunchedEffect(locked, returns) {
        if (locked) return@LaunchedEffect
        val onScreen = backStack.filterIsInstance<Screen.Chat>().map { it.id }.toSet()
        val gone = withContext(Dispatchers.IO) { Retention.sweep(onScreen) }
        if (gone > 0) Notifications.refreshSummary(activity)
    }

    // A tapped notification lands in its conversation. Above the locker, unlike the composer below:
    // the back stack is out of sight until Echo is unlocked, so the passcode opens straight onto the
    // chat instead of showing the inbox on the way there.
    LaunchedEffect(pendingThread.value) {
        val id = pendingThread.value ?: return@LaunchedEffect
        pendingThread.value = null
        // One chat takes another's place, or a morning of notifications is a morning of going back.
        // Anything else stays underneath, a half-written message included.
        val chat = Screen.Chat(id)
        if (backStack.last() is Screen.Chat) replaceTop(chat) else push(chat)
    }

    // --- The locker gates everything ---
    if (locked || rekeying) {
        val biometricEnabled = !rekeying && hasPin && fingerprintWorks &&
            biometricAvailable(activity) && BiometricKey.isArmed()
        LockScreen(
            hasPin = hasPin && !rekeying,
            onPinEntered = { pin ->
                if (rekeying) {
                    // A refused change means the archive key would not re-wrap under the new
                    // passcode, so the old one is still the passcode. Staying in the flow is
                    // the only safe answer — see LockState.setPin.
                    val changed = withContext(Dispatchers.IO) { LockState.setPin(pin) }
                    if (changed) rekeying = false
                    changed
                } else if (hasPin) {
                    withContext(Dispatchers.IO) { LockState.verifyPin(pin) }
                } else {
                    withContext(Dispatchers.IO) { LockState.setPin(pin) }
                }
            },
            onBiometric = if (biometricEnabled) {
                { showBiometricPrompt(activity) }
            } else null
        )
        return
    }

    // --- SMS permission gate ---
    if (!smsGranted) {
        val rationale = SMS_PERMS.any { activity.shouldShowRequestPermissionRationale(it) }
        PermissionScreen(
            permanentlyDenied = asked && !rationale,
            onSetDefaultSmsApp = { requestDefaultSms() },
            onGrant = { LockState.beginTrustedExcursion(); permLauncher.launch(FIRST_PERMS) },
            onOpenSettings = { openAppSettings(activity) }
        )
        LaunchedEffect(Unit) {
            if (!asked) { LockState.beginTrustedExcursion(); permLauncher.launch(FIRST_PERMS) }
        }
        return
    }

    // An empty Echo may be one that was uninstalled, so it asks, and goes on asking until it has an
    // answer: starting fresh, or a restore that was seen through. One given up half-way is not an
    // answer, and neither is Android closing Echo behind the file picker.
    LaunchedEffect(Unit) {
        if (SecureStore.getString(WELCOMED_FLAG) == null && !welcoming) {
            if (MessageStore.conversations.value.isEmpty()) welcoming = true
            else SecureStore.putString(WELCOMED_FLAG, "1")
        }
    }

    // One-time import of the phone's existing SMS history after access is granted, and after the
    // question above is answered. It used to start while that was still on the screen, so a backup
    // went in on top of the phone's own copies of the same texts, which have no stars, are in no
    // archive and are dated a little differently. This way round, they only fill in what is missing.
    //
    // Skipped in debug builds, which are meant to hold seeded threads and nothing real — see
    // DebugTools.
    LaunchedEffect(welcoming, restoreUnderWay) {
        if (SecureStore.getString(WELCOMED_FLAG) == null || restoreUnderWay) return@LaunchedEffect
        if (DebugTools.IMPORTS_PHONE_SMS && SecureStore.getString(IMPORTED_FLAG) == null) {
            // Marked done only once it is: an import that failed is tried again next time.
            if (SmsImporter.importExisting(activity) != null) SecureStore.putString(IMPORTED_FLAG, "1")
        }
        if (SecureStore.getString(IMPORTED_FLAG) != null) SmsImporter.handBack(activity)
    }

    LaunchedEffect(welcoming, conversations.isEmpty(), restoreUnderWay) {
        if (!welcoming && SecureStore.getString(WELCOMED_FLAG) != null && conversations.isNotEmpty() &&
            !restoreUnderWay && BackupFolder.SUPPORTED &&
            !AutoBackup.state.value.on && SecureStore.getString(AUTO_BACKUP_OFFERED_FLAG) == null
        ) offeringBackup = true
    }

    // Offer to become the default SMS app once, for reliable delivery.
    LaunchedEffect(Unit) {
        if (!isDefaultSms && SecureStore.getString(DEFAULT_PROMPTED_FLAG) == null) {
            SecureStore.putString(DEFAULT_PROMPTED_FLAG, "1")
            requestDefaultSms()
        }
    }

    // Ask once for contacts (names) and notifications — both optional, non-blocking.
    LaunchedEffect(Unit) {
        if (SecureStore.getString(OPTIONAL_PERMS_FLAG) == null) {
            SecureStore.putString(OPTIONAL_PERMS_FLAG, "1")
            val perms = buildList {
                add(Manifest.permission.READ_CONTACTS)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    add(Manifest.permission.POST_NOTIFICATIONS)
            }.toTypedArray()
            LockState.beginTrustedExcursion()
            optionalPermLauncher.launch(perms)
        }
    }

    // Back from any pushed screen returns to the one beneath it; at the inbox the gesture
    // falls through to the system, which is the only place leaving the app is intended.
    BackHandler(enabled = backStack.size > 1) { pop() }

    // A tapped sms: link, or text shared to Echo, opens the composer — but only once the
    // locker and the permission gate are behind us, which is why it waits here as state
    // rather than being acted on in onCreate.
    LaunchedEffect(pendingCompose.value) {
        val target = pendingCompose.value
        if (target != null) {
            pendingCompose.value = null
            // The same link again is someone coming back to the message it opened, half-written or not.
            val open = backStack.last() as? Screen.NewMessage
            if (open == null || !open.draft.answers(target.addresses, target.body))
                push(Screen.NewMessage(target.addresses, target.body))
        }
    }

    @Composable
    fun Show(s: Screen) {
        when (s) {
            is Screen.Inbox -> ConversationListScreen(
                conversations = folders.inbox,
                onOpen = { push(Screen.Chat(it)) },
                onCompose = { push(Screen.NewMessage()) },
                onContacts = { push(Screen.Contacts) },
                onVault = vault?.let { { activity.startActivity(it) } },
                onSettings = { push(Screen.Settings) },
                // Every one of these moves the unread set, and the shade is a view onto it:
                // a notification left standing after the inbox has been told the thread is
                // read would go on offering messages that have been read.
                onDelete = { delete(it) },
                onMarkRead = { id ->
                    MessageStore.markRead(id)
                    conversations.firstOrNull { it.id == id }
                        ?.let { Notifications.clearThread(activity, it.title) }
                },
                onMarkUnread = { MessageStore.markUnread(it); Notifications.refreshSummary(activity) },
                onTogglePin = { Pins.toggle(it) },
                spam = folders.spam,
                onOpenSpam = { push(Screen.Spam) },
                onBlock = { block(it) },
                archived = folders.archived,
                inArchive = inArchive,
                onInArchive = { inArchive = it },
                onArchive = { archive(it) },
                onUnarchive = { unarchive(it) },
                onToggleMute = { toggleMute(it) },
                deletedMessages = recentlyDeleted.sumOf { it.conversation.messages.size },
                onOpenDeleted = { push(Screen.RecentlyDeleted) },
                starred = conversations.sumOf { c -> c.messages.count { it.starred } },
                onOpenStarred = { push(Screen.Starred) },
                snackbar = snackbar
            )
            is Screen.Chat -> {
                val convo = conversations.firstOrNull { it.id == s.id }
                // A notification can outlast the conversation it is about. The store is asked, because
                // a thread made a moment ago is in it before it is in the list above.
                LaunchedEffect(Unit) {
                    if (MessageStore.isOpen && MessageStore.conversation(s.id) == null) pop()
                }
                // Clear the unread badge on open, and again if a new text lands while it's open.
                // The thread's notification goes with it, read or not: it now replays the
                // unread messages, so one left standing in the shade would keep offering texts
                // that are being read here.
                //
                // Open means on the screen. With auto-lock set to wait, this goes on running after
                // Echo has been left, and an answer from the person last written to was marked read
                // and its notification taken down before anybody had seen it.
                //
                // A notice that a text to them was not sent goes as well, or it would still be there
                // saying so after the text had been sent again from here.
                val failed = convo?.messages?.count { it.status == MsgStatus.FAILED }
                LaunchedEffect(s.id, convo?.unreadCount, failed) {
                    val address = convo?.title ?: return@LaunchedEffect
                    activity.lifecycle.withResumed {
                        if (convo.hasUnread) MessageStore.markRead(s.id)
                        Notifications.clearThread(activity, address)
                        Notifications.clearNotSent(activity, address)
                    }
                }
                val retention by Retention.policy.collectAsState()
                val waiting by Scheduled.messages.collectAsState()
                var askingKeepFor by remember { mutableStateOf(false) }
                if (askingKeepFor) RetentionDialog(
                    policy = retention,
                    conversationId = s.id,
                    onSave = { keep ->
                        askingKeepFor = false
                        Retention.setThread(s.id, keep)
                        // Every message may have been old enough, and then there is no thread.
                        applyRetention { if (backStack.last() == s && MessageStore.conversation(s.id) == null) pop() }
                    },
                    onDismiss = { askingKeepFor = false }
                )
                ChatScreen(
                    conversation = convo,
                    onAutoDelete = { askingKeepFor = true },
                    scheduled = waiting.filter { it.conversationId == s.id },
                    onSchedule = { body, at ->
                        convo != null && schedule(
                            ScheduledMessage(
                                UUID.randomUUID().toString(), s.id, convo.title, body, at, convo.replySubscriptionId
                            )
                        )
                    },
                    // A new time is a new start: whatever happened to the old one is settled.
                    onReschedule = { message, at ->
                        schedule(message.copy(sendAt = at, attempted = false, told = false))
                    },
                    onSendScheduled = { Scheduler.send(activity, it.id); Scheduler.arm(activity) },
                    onCancelScheduled = { Scheduled.remove(it.id); Scheduler.arm(activity) },
                    onBack = { pop() },
                    onSend = { body ->
                        if (convo != null) {
                            Drafts.clear(s.id)
                            // Replies go out on the line the thread came in on; on a
                            // single-SIM phone that is the default, as before.
                            if (convo.channel == Channel.SMS)
                                SmsSender.send(activity, convo.title, body, convo.replySubscriptionId)
                            else MessageStore.addOutgoing(s.id, body)
                        }
                    },
                    initialDraft = Drafts.get(s.id),
                    // A draft belongs to a thread that still exists — deleting the chat while
                    // something is half-typed must not resurrect it in the inbox. Locking
                    // takes this screen away with every thread already gone from the store,
                    // so the question is only asked of an open archive: see keepsDraft.
                    onDraftChange = { text ->
                        val exists = MessageStore.conversation(s.id) != null
                        if (keepsDraft(MessageStore.isOpen, exists)) Drafts.set(s.id, text)
                        else Drafts.clear(s.id)
                    },
                    // If that was everything in it, the thread is gone — back out of it.
                    onDeleteConversation = {
                        delete(s.id)
                        if (MessageStore.conversation(s.id) == null) pop()
                    },
                    onDeleteMessages = { ids ->
                        delete(s.id, ids)
                        if (MessageStore.conversation(s.id) == null) pop()
                    },
                    onResend = { SmsSender.resend(activity, it) },
                    onStar = { ids, on -> MessageStore.setStarred(s.id, ids, on) },
                    openAt = s.at,
                    onExport = {
                        if (convo != null) {
                            exportingThread = s.id
                            LockState.beginTrustedExcursion()
                            transcriptLauncher.launch(Transcript.fileName(Contacts.nameFor(activity, convo.title)))
                        }
                    },
                    onForward = { push(Screen.NewMessage(body = it)) },
                    // Not onSend, which would throw away a reply half-typed in the composer.
                    onReact = { text ->
                        if (convo != null) SmsSender.send(activity, convo.title, text, convo.replySubscriptionId)
                    },
                    blockedBy = convo?.let { BlockedBy.of(it.title, echoBlocked, phoneBlocked) },
                    onBlock = { convo?.let { block(it.title) } },
                    onUnblock = { convo?.let { unblock(it.title) } },
                    muted = convo != null && convo.channel == Channel.SMS &&
                        PhoneNumbers.key(convo.title) in mutedKeys,
                    onToggleMute = { convo?.let { toggleMute(it.title) } },
                    archived = s.id in archivedIds,
                    onToggleArchive = {
                        if (s.id in archivedIds) unarchive(s.id) else { archive(s.id); pop() }
                    },
                    snackbar = snackbar
                )
            }
            is Screen.NewMessage -> NewMessageScreen(
                draft = s.draft,
                onBack = { pop() },
                onSend = { addresses, body ->
                    addresses.forEach { SmsSender.send(activity, it, body) }
                    // One recipient jumps straight into that thread — replacing the composer,
                    // so back returns to wherever the compose started. A broadcast to several
                    // just closes the composer; each new thread is waiting in the inbox.
                    if (addresses.size == 1)
                        replaceTop(Screen.Chat(MessageStore.conversationId(Channel.SMS, addresses.first())))
                    else pop()
                }
            )
            is Screen.Starred -> StarredScreen(
                conversations = conversations,
                onOpen = { thread, message -> push(Screen.Chat(thread, message)) },
                onBack = { pop() }
            )
            is Screen.Spam -> SpamScreen(
                conversations = folders.spam,
                blockedBy = { BlockedBy.of(it, echoBlocked, phoneBlocked) },
                onOpen = { push(Screen.Chat(it)) },
                onBack = { pop() },
                onUnblock = { unblock(it) },
                onDelete = { delete(it) },
                snackbar = snackbar
            )
            is Screen.RecentlyDeleted -> RecentlyDeletedScreen(
                items = recentlyDeleted,
                onRestore = { restoreDeleted(it) },
                onDeleteNow = { Trash.discard(it) },
                onEmpty = { Trash.empty() },
                onBack = { pop() }
            )
            is Screen.Contacts -> ContactsScreen(
                // Contacts can also be reached through Settings, and Chats means the inbox.
                onChats = { while (backStack.size > 1) pop() },
                onVault = vault?.let { { activity.startActivity(it) } },
                onMessage = { number -> push(Screen.NewMessage(listOf(number))) }
            )
            is Screen.Settings -> SettingsScreen(
                isDefaultSmsApp = isDefaultSms,
                onSetDefaultSmsApp = { requestDefaultSms() },
                onImportExisting = {
                    if (SmsImporter.canRead(activity)) importTexts()
                    else {
                        LockState.beginTrustedExcursion()
                        readSmsLauncher.launch(Manifest.permission.READ_SMS)
                    }
                },
                onManageContacts = { push(Screen.Contacts) },
                onChangePin = { rekeying = true },
                onKeepFor = { Retention.setEverywhere(it); applyRetention() },
                onExportBackup = { passphrase ->
                    pendingPassphrase = passphrase
                    // The document picker backgrounds the app; without this the locker
                    // would demand the passcode on the way back, as it used to for the
                    // contact picker and the permission dialogs.
                    LockState.beginTrustedExcursion()
                    exportLauncher.launch(backupFileName())
                },
                onAutoBackup = { turnOnAutoBackup(it) },
                onBackUpNow = { backUpNow() },
                onRestoreBackup = {
                    LockState.beginTrustedExcursion()
                    // Any file: a backup can be renamed, and file managers disagree about
                    // what MIME type a .echobak is. Backup.peek rejects anything that isn't one.
                    restoreLauncher.launch(arrayOf("*/*"))
                },
                onBack = { pop() }
            )
        }
    }

    // Going back finds a screen as it was left: how far down it was, and what was being looked for.
    // A pushed screen takes the one beneath it away, and the inbox used to come back from every chat
    // scrolled to the top with the search gone.
    //
    // Kept in this process and nowhere else. With the activity's registry in reach, whatever was
    // typed into a search would also go into the state Android holds for an app it may have to bring
    // back. It sits below the locker, so an unlocked Echo opens on what is newest.
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        val places = rememberSaveableStateHolder()
        Crossfade(targetState = screen, animationSpec = tween(280), label = "screen") { s ->
            places.SaveableStateProvider(s) { Show(s) }
            // Closed rather than covered, so it opens from the top the next time.
            DisposableEffect(s) { onDispose { if (s !in backStack) places.removeState(s) } }
        }
    }

    // The restore prompts overlay whichever screen is showing. Held outside the Crossfade so
    // the flow survives the user navigating, and ordered so the summary replaces the
    // passphrase prompt once the file has actually been opened.
    val pendingPayload = restorePayload
    val pendingBytes = restoreBytes
    when {
        pendingPayload != null -> RestoreConfirmDialog(
            payload = pendingPayload,
            onDismiss = { endRestore() },
            onConfirm = {
                val passphrase = restorePassphrase
                val carryOn = passphrase != null && pendingPayload.automaticEvery > 0 &&
                    BackupFolder.SUPPORTED && !AutoBackup.state.value.on
                // Said here rather than after, or the offer to back up would slip in between.
                if (carryOn) SecureStore.putString(AUTO_BACKUP_OFFERED_FLAG, "1")
                endRestore()
                welcoming = false
                restoring = true
                scope.launch {
                    // Writes every store — off the main thread, like the export.
                    val result = withContext(Dispatchers.IO) {
                        Restore.apply(pendingPayload).also {
                            // Locked part-way, it kept no messages, and Echo has to ask again.
                            if (MessageStore.isOpen) SecureStore.putString(WELCOMED_FLAG, "1")
                        }
                    }
                    restoring = false
                    Toast.makeText(activity, result.summary, Toast.LENGTH_LONG).show()
                    if (carryOn) turnOnAutoBackup(passphrase!!, pendingPayload.automaticEvery)
                }
            }
        )
        pendingBytes != null -> RestorePassphraseDialog(
            error = restoreError,
            busy = restoreBusy,
            onDismiss = { endRestore() },
            onConfirm = { passphrase ->
                restoreBusy = true
                scope.launch {
                    val decoded = withContext(Dispatchers.IO) {
                        runCatching { Backup.decode(pendingBytes, passphrase) }
                    }
                    restoreBusy = false
                    decoded
                        .onSuccess { restoreError = null; restorePassphrase = passphrase; restorePayload = it }
                        // A wrong passphrase keeps the prompt open rather than dumping the
                        // user back to Settings to pick the file all over again.
                        .onFailure { restoreError = it.message ?: "Couldn't read that backup." }
                }
            }
        )
        // Stays up behind the file picker, for whoever comes back without a file.
        welcoming -> WelcomeBackDialog(
            onRestore = {
                LockState.beginTrustedExcursion()
                restoreLauncher.launch(arrayOf("*/*"))
            },
            onFresh = { welcoming = false; SecureStore.putString(WELCOMED_FLAG, "1") }
        )
        offeringBackup -> AutoBackupSetup(
            alreadyOn = false,
            onDismiss = { offeringBackup = false; SecureStore.putString(AUTO_BACKUP_OFFERED_FLAG, "1") },
            onConfirm = { offeringBackup = false; turnOnAutoBackup(it) }
        )
    }
}

private fun hasSmsPerms(context: Context): Boolean =
    SMS_PERMS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

/** Stamped into a backup so a future restore can tell which build wrote the file. */
private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        .getOrNull() ?: "unknown"

/** The name offered in the file picker. The user can change it; the date makes them distinct. */
private fun backupFileName(): String =
    "echo-backup-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".echobak"

private fun openAppSettings(activity: FragmentActivity) {
    activity.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
    )
}

/**
 * Lays the app out under the status and navigation bars, with their icons dark on a light
 * screen and light on a dark one.
 *
 * The icons used to come from the window theme alone, which asked for dark ones in every
 * mode, so in dark mode the clock and battery were drawn black on black. Android 15 and later
 * put every app under its bars whatever it asks for; this does the same on older phones, which
 * is what the screens' inset padding was written for.
 *
 * The scrims only show before Android 10, which does not shade the navigation buttons itself.
 * They are the activity library's own defaults, which it keeps private.
 */
private fun ComponentActivity.drawUnderBars(dark: Boolean) = enableEdgeToEdge(
    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark }
)

private val LIGHT_SCRIM = Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)

/** What [isSystemInDarkTheme] reads, for the one place that runs before composition. */
private fun isNight(config: Configuration): Boolean =
    (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

// Class 3 ("strong") biometrics only: convenience unlocks like camera-based face
// recognition are too easy to spoof to guard a private message archive.
private fun biometricAvailable(activity: FragmentActivity): Boolean =
    BiometricManager.from(activity)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

/**
 * Unlocks with a fingerprint — which since S07 means *decrypting with one*, not merely being
 * approved by one.
 *
 * The prompt is handed a `Cipher` initialised against a Keystore key that will not perform an
 * operation until the platform says who is holding the phone, and the archive is opened with
 * the cipher that comes back authorised. A successful prompt with nothing to decrypt therefore
 * cannot open an empty Echo: if [BiometricKey] has no usable key — a new fingerprint was
 * enrolled, most likely — there is no prompt at all and the passcode is the way in.
 */
private fun showBiometricPrompt(activity: FragmentActivity) {
    val cipher = BiometricKey.unwrapCipher() ?: return
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            val authorised = result.cryptoObject?.cipher ?: return
            activity.lifecycleScope.launch(Dispatchers.IO) {
                LockState.unlockWith { BiometricKey.open(authorised) }
            }
        }
    })
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(activity.getString(R.string.lock_biometric_title))
        .setSubtitle(activity.getString(R.string.lock_biometric_subtitle))
        .setNegativeButtonText(activity.getString(R.string.lock_biometric_fallback))
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()
    prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
}
