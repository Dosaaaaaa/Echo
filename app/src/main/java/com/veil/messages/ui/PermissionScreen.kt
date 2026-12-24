package com.veil.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.OnAccent
import com.veil.messages.ui.theme.SecondaryText

/** Shown after unlock when the SMS permissions haven't been granted yet. */
@Composable
fun PermissionScreen(
    permanentlyDenied: Boolean,
    onSetDefaultSmsApp: () -> Unit,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit
) {
    // This screen is a gate — if its buttons fall off the bottom in landscape there's no way
    // past it. The min-height keeps the content centred while it fits and lets it scroll once
    // it doesn't, instead of a centred column quietly clipping at both ends.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { Glow() }
    BoxWithConstraints(
        Modifier.fillMaxSize().systemBarsPadding()
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState())
                .fillMaxWidth()
                .heightIn(min = maxHeight)
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Sms, null, tint = OnAccent, modifier = Modifier.size(38.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("Allow text messages", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(
                "Echo needs SMS permission to send and receive your texts. They are stored " +
                    "encrypted on this device only — nothing is uploaded anywhere.",
                fontSize = 14.sp, color = SecondaryText, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            // Becoming the default SMS app grants the SMS permissions directly and
            // sidesteps the "restricted settings" block on sideloaded apps.
            Button(onClick = onSetDefaultSmsApp, modifier = Modifier.fillMaxWidth()) {
                Text("Set Echo as default SMS app")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Recommended — this grants SMS access instantly and makes delivery reliable.",
                fontSize = 12.sp, color = SecondaryText, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            if (permanentlyDenied) {
                Text(
                    "Or enable it manually: app info ▸ ⋮ ▸ Allow restricted settings ▸ Permissions ▸ SMS.",
                    fontSize = 13.sp, color = DangerRed, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                    Text("Open app settings")
                }
            } else {
                OutlinedButton(onClick = onGrant, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant SMS access only")
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onOpenSettings) { Text("Open app settings instead") }
            }
        }
    }
}
