package com.veil.vault

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.veil.vault.data.ContactStore
import com.veil.vault.data.SecureStore
import com.veil.vault.lock.LockState
import com.veil.vault.ui.ContactDetailScreen
import com.veil.vault.ui.ContactEditScreen
import com.veil.vault.ui.ContactsListScreen
import com.veil.vault.ui.LockScreen
import com.veil.vault.ui.SettingsScreen
import com.veil.vault.ui.theme.VaultTheme

private sealed interface Screen {
    data object List : Screen
    data class Detail(val id: String) : Screen
    data class Edit(val id: String?) : Screen   // null id = new contact
    data object Settings : Screen
}

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SecureStore.init(this)
        ContactStore.refresh()

        // Privacy: block screenshots and hide contents in the recent-apps preview.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        setContent {
            VaultTheme {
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
    val contacts by ContactStore.contacts.collectAsState()

    var screen by remember { mutableStateOf<Screen>(Screen.List) }
    var rekeying by remember { mutableStateOf(false) }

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

    Crossfade(targetState = screen, animationSpec = tween(280), label = "screen") { s ->
        when (s) {
            is Screen.List -> ContactsListScreen(
                onOpen = { screen = Screen.Detail(it) },
                onAdd = { screen = Screen.Edit(null) },
                onSettings = { screen = Screen.Settings }
            )
            is Screen.Detail -> {
                val contact = contacts.firstOrNull { it.id == s.id }
                ContactDetailScreen(
                    contact = contact,
                    onBack = { screen = Screen.List },
                    onEdit = { screen = Screen.Edit(s.id) },
                    onDelete = { ContactStore.delete(s.id); screen = Screen.List },
                    onToggleFavorite = { ContactStore.toggleFavorite(s.id) }
                )
            }
            is Screen.Edit -> {
                val initial = s.id?.let { id -> contacts.firstOrNull { it.id == id } }
                ContactEditScreen(
                    initial = initial,
                    onBack = { screen = if (s.id != null) Screen.Detail(s.id) else Screen.List },
                    onSave = { draft ->
                        val id = ContactStore.save(draft)
                        screen = Screen.Detail(id)
                    }
                )
            }
            is Screen.Settings -> SettingsScreen(
                onChangePin = { rekeying = true },
                onBack = { screen = Screen.List }
            )
        }
    }
}

// Class 3 ("strong") biometrics only: convenience unlocks like camera-based face
// recognition are too easy to spoof to guard a private address book.
private fun biometricAvailable(activity: FragmentActivity): Boolean =
    BiometricManager.from(activity)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

private fun showBiometricPrompt(activity: FragmentActivity, onSuccess: () -> Unit) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
    })
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Vault")
        .setSubtitle("Use biometrics to open your contacts")
        .setNegativeButtonText("Use Passcode")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()
    prompt.authenticate(info)
}
