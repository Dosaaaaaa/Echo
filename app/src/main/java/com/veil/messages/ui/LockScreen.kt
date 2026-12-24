package com.veil.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.lock.LockState
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.OnAccent
import com.veil.messages.ui.theme.SecondaryText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PIN_LEN = 6

/**
 * The locker UI. When [hasPin] is false it runs a two-step "create PIN" flow;
 * otherwise it asks for the existing PIN. [onPinEntered] returns true to accept, and may take
 * seconds over it: checking the passcode is slow on purpose, and opening reads every message.
 *
 * Since S07 a refusal from [onPinEntered] can mean one of two different things, and the screen
 * has to say which: a passcode that was checked and is wrong, or one that could not be checked
 * at all. The second is not answered by trying again, so it does not pretend to be.
 */
@Composable
fun LockScreen(
    hasPin: Boolean,
    onPinEntered: suspend (String) -> Boolean,
    onBiometric: (() -> Unit)?
) {
    val context = LocalContext.current
    var entry by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val damaged by LockState.damaged.collectAsState()
    val opening by LockState.opening.collectAsState()
    // Set at the sixth digit, before the work behind [opening] has had a chance to start.
    var submitting by remember { mutableStateOf(false) }
    val busy = opening || submitting
    val scope = rememberCoroutineScope()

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
        busy -> stringResource(R.string.lock_title_opening)
        hasPin -> stringResource(R.string.lock_title_enter)
        firstPin == null -> stringResource(R.string.lock_title_create)
        else -> stringResource(R.string.lock_title_confirm)
    }

    suspend fun submit(pin: String) {
        if (hasPin) {
            if (!onPinEntered(pin)) {
                entry = ""
                val left = LockState.FREE_ATTEMPTS - LockState.attempts.value
                error = if (left in 1 until LockState.FREE_ATTEMPTS)
                    context.resources.getQuantityString(R.plurals.lock_wrong_with_tries, left, left)
                else context.getString(R.string.lock_wrong)
            }
        } else {
            if (firstPin == null) { firstPin = pin; entry = ""; error = null }
            // A refusal here is a passcode that could not be *changed* — the archive key would
            // not re-wrap — so the old one is still the way in and saying so is the only honest
            // thing on screen.
            else if (firstPin == pin) {
                if (!onPinEntered(pin)) {
                    error = context.getString(R.string.lock_change_failed)
                    firstPin = null
                    entry = ""
                }
            } else { error = context.getString(R.string.lock_mismatch); firstPin = null; entry = "" }
        }
    }

    fun onDigit(d: String) {
        if (lockedOut || busy) return
        if (entry.length >= PIN_LEN) return
        error = null
        entry += d
        if (entry.length == PIN_LEN) {
            submitting = true
            scope.launch {
                try { submit(entry) } finally { submitting = false }
                // Accepted, and still here: Echo was locked again before it finished opening.
                if (entry.length == PIN_LEN && !LockState.opening.value) entry = ""
            }
        }
    }

    val statusMsg = when {
        lockedOut -> stringResource(R.string.lock_cooldown, remainingSec.toInt())
        // A damaged locker outranks "incorrect": it is the reason the passcode is being
        // refused, and it is the one message here that another guess will not change.
        damaged && hasPin -> stringResource(R.string.lock_damaged)
        else -> error
    }
    val onBackspace = { if (!busy) { entry = entry.dropLast(1); error = null } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { Glow() }
    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
        // Stacked, the locker wants ~710dp of height. A landscape phone offers less than half
        // that, and the fixed layout simply overflowed: everything below the first keypad row
        // fell off the bottom, leaving 1, 2 and 3 as the only reachable digits — no way to
        // finish a 6-digit passcode, and no way into the app. Side-by-side when the screen is
        // wide and short; otherwise stacked but sized to the height actually available, since
        // a short portrait screen overflows the same way. Keys never shrink below the 48dp
        // touch target, so both branches scroll as a last resort rather than clip a digit.
        val scroll = rememberScrollState()
        // Side by side only pays off with room for both halves: the keypad and the gaps take
        // ~296dp, and the row of PIN dots is a fixed 186dp that can't shrink to share.
        if (maxWidth > maxHeight && maxHeight < 560.dp && maxWidth >= 480.dp) {
            val vGap = 10.dp
            // Four rows and their gaps have to fit between the vertical padding.
            val keySize = ((maxHeight - 24.dp - vGap * 3) / 4).coerceIn(48.dp, 64.dp)
            Row(
                Modifier.verticalScroll(scroll).fillMaxWidth().heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    LockBranding(title, compact = true)
                    Spacer(Modifier.height(16.dp))
                    PinDots(entry.length)
                    Spacer(Modifier.height(10.dp))
                    StatusLine(statusMsg)
                }
                Keypad(
                    keySize = keySize, hGap = 16.dp, vGap = vGap,
                    showBiometric = hasPin && onBiometric != null,
                    showBackspace = entry.isNotEmpty(),
                    onDigit = ::onDigit, onBiometric = { if (!busy) onBiometric?.invoke() }, onBackspace = onBackspace
                )
            }
        } else {
            val short = maxHeight < 720.dp
            val topSpace = if (short) 20.dp else 64.dp
            val bottomSpace = if (short) 16.dp else 40.dp
            val vGap = if (short) 12.dp else 16.dp
            // Everything above the keypad — badge, wordmark, title, dots, status line, the 24dp
            // that separates them from the keys — plus the screen padding. Whatever is left
            // over is divided between the four keypad rows.
            val reserved = 224.dp + 24.dp + 48.dp + topSpace + bottomSpace + vGap * 3
            val keySize = ((maxHeight - reserved) / 4).coerceIn(48.dp, 72.dp)
            Column(
                Modifier.verticalScroll(scroll).fillMaxWidth().heightIn(min = maxHeight)
                    .padding(24.dp).padding(top = topSpace, bottom = bottomSpace),
                horizontalAlignment = Alignment.CenterHorizontally,
                // Slack goes between the branding and the keypad, which keeps the keypad on
                // the bottom edge — the same shape the weighted spacer used to give us.
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LockBranding(title, compact = short)
                    Spacer(Modifier.height(if (short) 20.dp else 28.dp))
                    PinDots(entry.length)
                    Spacer(Modifier.height(12.dp))
                    StatusLine(statusMsg)
                    Spacer(Modifier.height(24.dp))
                }
                Keypad(
                    keySize = keySize, hGap = if (short) 20.dp else 24.dp, vGap = vGap,
                    showBiometric = hasPin && onBiometric != null,
                    showBackspace = entry.isNotEmpty(),
                    onDigit = ::onDigit, onBiometric = { if (!busy) onBiometric?.invoke() }, onBackspace = onBackspace
                )
            }
        }
    }
}

@Composable
private fun LockBranding(title: String, compact: Boolean) {
    val badge = if (compact) 48.dp else 64.dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(badge).clip(CircleShape).background(Accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Lock, contentDescription = null, tint = OnAccent,
                modifier = Modifier.size(badge / 2)
            )
        }
        Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
        Text(
            "Echo",
            style = if (compact) MaterialTheme.typography.headlineSmall
            else MaterialTheme.typography.headlineLarge
        )
        Spacer(Modifier.height(6.dp))
        Text(title, fontSize = 16.sp, color = SecondaryText)
    }
}

@Composable
private fun PinDots(filled: Int) {
    val said = stringResource(R.string.lock_digits_entered, filled, PIN_LEN)
    Row(Modifier.semantics { contentDescription = said }, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(PIN_LEN) { i ->
            Box(
                Modifier.size(16.dp).clip(CircleShape)
                    .then(
                        if (i < filled) Modifier.background(Accent)
                        else Modifier.border(1.5.dp, SecondaryText.copy(alpha = 0.5f), CircleShape)
                    )
            )
        }
    }
}

/** Always occupies a line so the keypad doesn't jump when an error appears. */
@Composable
private fun StatusLine(message: String?) {
    Text(
        message ?: " ", color = DangerRed, fontSize = 14.sp,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun Keypad(
    keySize: Dp,
    hGap: Dp,
    vGap: Dp,
    showBiometric: Boolean,
    showBackspace: Boolean,
    onDigit: (String) -> Unit,
    onBiometric: () -> Unit,
    onBackspace: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(vGap)
    ) {
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(hGap)) {
                row.forEach { d -> KeypadButton(d, keySize) { onDigit(d) } }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(hGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // bottom-left: biometric (only when unlocking an existing PIN). Both corners answer
            // across the whole key, as the digits do, and not just where the icon is drawn.
            Box(
                Modifier.size(keySize).clip(CircleShape).clickable(enabled = showBiometric) { onBiometric() },
                contentAlignment = Alignment.Center
            ) {
                if (showBiometric) {
                    Icon(
                        Icons.Filled.Fingerprint,
                        contentDescription = stringResource(R.string.lock_biometric),
                        tint = Accent,
                        modifier = Modifier.size(keySize / 2)
                    )
                }
            }
            KeypadButton("0", keySize) { onDigit("0") }
            Box(
                Modifier.size(keySize).clip(CircleShape).clickable(enabled = showBackspace) { onBackspace() },
                contentAlignment = Alignment.Center
            ) {
                if (showBackspace) {
                    Icon(
                        Icons.AutoMirrored.Filled.Backspace,
                        contentDescription = stringResource(R.string.lock_delete_digit),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(keySize / 2.6f)
                    )
                }
            }
        }
    }
}

@Composable
private fun KeypadButton(label: String, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).glass(CircleShape, solid = MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.Light,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
