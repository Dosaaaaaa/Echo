package com.veil.vault.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.vault.ui.theme.SecondaryText
import com.veil.vault.ui.theme.avatarGradient

/**
 * The single header used across every screen so the app reads as one considered
 * product. Renders an iOS-style large title with an optional quiet subtitle, a back
 * affordance, and trailing actions — all on a shared grid.
 */
@Composable
fun AppHeader(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = SecondaryText,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(Modifier.statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineLarge)
                if (subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        fontSize = 13.sp,
                        color = subtitleColor,
                        fontWeight = if (subtitleColor == SecondaryText) FontWeight.Normal else FontWeight.Medium
                    )
                }
            }
        }
    }
}

/**
 * A grouped settings surface: related rows sit together on a single rounded,
 * lightly-raised card with an optional small-caps caption above.
 */
@Composable
fun SettingsGroup(
    caption: String? = null,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        if (caption != null) {
            Text(
                caption.uppercase(),
                fontSize = 12.sp,
                letterSpacing = 0.6.sp,
                fontWeight = FontWeight.SemiBold,
                color = SecondaryText,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 2.dp,
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(vertical = 4.dp)) { content() }
        }
    }
}

/** A gradient, gem-toned avatar carrying the contact's initial. Shared across screens. */
@Composable
fun Avatar(name: String, size: Int = 52) {
    Box(
        Modifier.size(size.dp)
            .shadow(4.dp, CircleShape)
            .clip(CircleShape)
            .background(avatarGradient(name)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
            color = Color.White,
            fontSize = (size * 0.4f).sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
