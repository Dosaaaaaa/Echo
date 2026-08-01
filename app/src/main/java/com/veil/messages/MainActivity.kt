package com.veil.messages

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.veil.messages.data.Channel
import com.veil.messages.data.MessageStore
import com.veil.messages.data.SecureStore
import com.veil.messages.lock.LockState
import com.veil.messages.sms.SmsImporter
import com.veil.messages.sms.SmsSender
import com.veil.messages.util.Contacts
import com.veil.messages.util.DefaultSms
import com.veil.messages.ui.ChatScreen
import com.veil.messages.ui.ContactsScreen
import com.veil.messages.ui.ConversationListScreen
import com.veil.messages.ui.LockScreen
import com.veil.messages.ui.NewMessageScreen
import com.veil.messages.ui.PermissionScreen
import com.veil.messages.ui.SettingsScreen
import com.veil.messages.ui.theme.VeilTheme
import kotlinx.coroutines.launch

private const val IMPORTED_FLAG = "sms_imported_v1"
private const val DEFAULT_PROMPTED_FLAG = "default_sms_prompted_v1"
private const val OPTIONAL_PERMS_FLAG = "optional_perms_asked_v1"

private val SMS_PERMS = arrayOf(
    Manifest.permission.RECEIVE_SMS,
    Manifest.permission.READ_SMS,
    Manifest.permission.SEND_SMS
)

private sealed interface Screen {
    data object List : Screen
    data class Chat(val id: String) : Screen
    data class NewMessage(val address: String? = null) : Screen
    data object Settings : Screen
    data object Contacts : Screen
}

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SecureStore.init(this)
        MessageStore.load()

        setContent {
            VeilTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppRoot(activity = this)
                }
            }
        }
    }
}

@Composable
private fun AppRoot(activity: FragmentActivity) {
    val locked by LockState.locked.collectAsState()
    val conversations by MessageStore.conversations.collectAsState()

    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<Screen>(Screen.List) }
    var rekeying by remember { mutableStateOf(false) }

    var smsGranted by remember { mutableStateOf(hasSmsPerms(activity)) }
    var asked by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        asked = true
        smsGranted = hasSmsPerms(activity)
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

    // Re-check whenever the user returns (e.g. after granting in system Settings).
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                smsGranted = hasSmsPerms(activity)
                isDefaultSms = DefaultSms.isDefault(activity)
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    val hasPin = LockState.hasPin()

    // --- The locker gates everything ---
    if (locked || rekeying) {
        val biometricEnabled = !rekeying && hasPin && biometricAvailable(activity)
        LockScreen(
            hasPin = hasPin && !rekeying,
            onPinEntered = { pin ->
                if (rekeying) {
                    LockState.setPin(pin); rekeying = false; true
                } else if (hasPin) {
                    LockState.verifyPin(pin)
                } else {
                    LockState.setPin(pin); true
                }
            },
            onBiometric = if (biometricEnabled) {
                { showBiometricPrompt(activity) { LockState.unlock() } }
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
            onGrant = { LockState.beginTrustedExcursion(); permLauncher.launch(SMS_PERMS) },
            onOpenSettings = { openAppSettings(activity) }
        )
        LaunchedEffect(Unit) {
            if (!asked) { LockState.beginTrustedExcursion(); permLauncher.launch(SMS_PERMS) }
        }
        return
    }

    // One-time import of the phone's existing SMS history after access is granted.
    LaunchedEffect(Unit) {
        if (SecureStore.getString(IMPORTED_FLAG) == null) {
            SecureStore.putString(IMPORTED_FLAG, "1")
            SmsImporter.importExisting(activity)
        }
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

    Crossfade(targetState = screen, animationSpec = tween(280), label = "screen") { s ->
        when (s) {
            is Screen.List -> ConversationListScreen(
                conversations = conversations,
                onOpen = { screen = Screen.Chat(it) },
                onCompose = { screen = Screen.NewMessage() },
                onContacts = { screen = Screen.Contacts },
                onSettings = { screen = Screen.Settings },
                onDelete = { MessageStore.deleteConversation(it) },
                onMarkRead = { MessageStore.markRead(it) },
                onMarkUnread = { MessageStore.markUnread(it) }
            )
            is Screen.Chat -> {
                val convo = conversations.firstOrNull { it.id == s.id }
                // Clear the unread badge on open, and again if a new text lands while it's open.
                LaunchedEffect(s.id, convo?.unreadCount) {
                    if (convo?.hasUnread == true) MessageStore.markRead(s.id)
                }
                ChatScreen(
                    conversation = convo,
                    onBack = { screen = Screen.List },
                    onSend = { body ->
                        if (convo != null) {
                            if (convo.channel == Channel.SMS) SmsSender.send(activity, convo.title, body)
                            else MessageStore.addOutgoing(s.id, body)
                        }
                    },
                    onDeleteConversation = {
                        MessageStore.deleteConversation(s.id)
                        screen = Screen.List
                    },
                    onDeleteMessage = { messageId ->
                        // If this was the last message, the thread is gone — return to the list.
                        MessageStore.deleteMessage(s.id, messageId)
                        if (MessageStore.conversation(s.id) == null) screen = Screen.List
                    }
                )
            }
            is Screen.NewMessage -> NewMessageScreen(
                onBack = { screen = Screen.List },
                onSend = { addresses, body ->
                    addresses.forEach { SmsSender.send(activity, it, body) }
                    // One recipient jumps straight into that thread; a broadcast to several
                    // returns to the inbox where each new thread now lives.
                    screen = if (addresses.size == 1)
                        Screen.Chat(MessageStore.conversationId(Channel.SMS, addresses.first()))
                    else Screen.List
                },
                initialNumber = s.address
            )
            is Screen.Contacts -> ContactsScreen(
                onBack = { screen = Screen.List },
                onMessage = { number -> screen = Screen.NewMessage(number) }
            )
            is Screen.Settings -> SettingsScreen(
                isDefaultSmsApp = isDefaultSms,
                onSetDefaultSmsApp = { requestDefaultSms() },
                onImportExisting = {
                    scope.launch {
                        val n = SmsImporter.importExisting(activity)
                        Toast.makeText(activity, "Imported $n message(s)", Toast.LENGTH_SHORT).show()
                    }
                },
                onManageContacts = { screen = Screen.Contacts },
                onChangePin = { rekeying = true },
                onBack = { screen = Screen.List }
            )
        }
    }
}

private fun hasSmsPerms(context: Context): Boolean =
    SMS_PERMS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

private fun openAppSettings(activity: FragmentActivity) {
    activity.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
    )
}

private fun biometricAvailable(activity: FragmentActivity): Boolean =
    BiometricManager.from(activity)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

private fun showBiometricPrompt(activity: FragmentActivity, onSuccess: () -> Unit) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
    })
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Echo")
        .setSubtitle("Use biometrics to open your messages")
        .setNegativeButtonText("Use Passcode")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        .build()
    prompt.authenticate(info)
}
