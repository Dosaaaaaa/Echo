package com.veil.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.lock.LockState
import com.veil.messages.ui.theme.AccentGradient
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.ui.theme.iMessageBlue
import kotlinx.coroutines.delay

private const val PIN_LEN = 6

/**
 * The locker UI. When [hasPin] is false it runs a two-step "create PIN" flow;
 * otherwise it asks for the existing PIN. [onPinEntered] returns true to accept.
 */
@Composable
fun LockScreen(
    hasPin: Boolean,
    onPinEntered: (String) -> Boolean,
    onBiometric: (() -> Unit)?
) {
    var entry by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    // Passcode attempt throttling: when locked out, block input and count down.
    val lockoutUntil by LockState.lockoutUntil.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val lockedOut = hasPin && now < lockoutUntil
    val remainingSec = ((lockoutUntil - now) / 1000L + 1L).coerceAtLeast(0L)
    LaunchedEffect(lockoutUntil) {
        while (System.currentTimeMillis() < lockoutUntil) {
            now = System.currentTimeMillis()
            delay(500)
        }
        now = System.currentTimeMillis()
    }
    LaunchedEffect(lockedOut) { if (lockedOut) entry = "" }

    val title = when {
        hasPin -> "Enter Passcode"
        firstPin == null -> "Create Passcode"
        else -> "Confirm Passcode"
    }

    fun submit(pin: String) {
        if (hasPin) {
            if (!onPinEntered(pin)) {
                entry = ""
                val left = LockState.FREE_ATTEMPTS - LockState.attempts.value
                error = if (left in 1 until LockState.FREE_ATTEMPTS) "Incorrect — $left tries left"
                else "Incorrect passcode"
            }
        } else {
            if (firstPin == null) { firstPin = pin; entry = ""; error = null }
            else if (firstPin == pin) { onPinEntered(pin) }
            else { error = "Passcodes didn't match"; firstPin = null; entry = "" }
        }
    }

    fun onDigit(d: String) {
        if (lockedOut) return
        if (entry.length >= PIN_LEN) return
        error = null
        entry += d
        if (entry.length == PIN_LEN) submit(entry)
    }

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(64.dp))
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(AccentGradient),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("Echo", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(6.dp))
        Text(title, fontSize = 16.sp, color = SecondaryText)
        Spacer(Modifier.height(28.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(PIN_LEN) { i ->
                Box(
                    Modifier.size(16.dp).clip(CircleShape)
                        .then(
                            if (i < entry.length) Modifier.background(AccentGradient)
                            else Modifier.border(1.5.dp, SecondaryText.copy(alpha = 0.5f), CircleShape)
                        )
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        val statusMsg = when {
            lockedOut -> "Too many attempts · try again in ${remainingSec}s"
            else -> error
        }
        Text(statusMsg ?: " ", color = DangerRed, fontSize = 14.sp)

        Spacer(Modifier.weight(1f))

        // Number pad
        val rows = listOf(listOf("1","2","3"), listOf("4","5","6"), listOf("7","8","9"))
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                row.forEach { d -> KeypadButton(d) { onDigit(d) } }
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            // bottom-left: biometric (only when unlocking an existing PIN)
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                if (hasPin && onBiometric != null) {
                    Icon(
                        Icons.Filled.Fingerprint, contentDescription = "Unlock with biometrics",
                        tint = iMessageBlue,
                        modifier = Modifier.size(34.dp).clickable { onBiometric() }
                    )
                }
            }
            KeypadButton("0") { onDigit("0") }
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                if (entry.isNotEmpty()) {
                    Icon(
                        Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp).clickable { entry = entry.dropLast(1); error = null }
                    )
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun KeypadButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 30.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface)
    }
}
