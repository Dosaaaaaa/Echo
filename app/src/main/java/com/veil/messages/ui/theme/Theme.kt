package com.veil.messages.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// --- Brand accents -------------------------------------------------------------
val iMessageBlue = Color(0xFF0A84FF)
val iMessageGreen = Color(0xFF34C759)

// A deeper companion tone for the accent. Paired with [iMessageBlue] it gives
// outgoing bubbles and the send button a subtle vertical sheen that reads as
// "lit from above" rather than a flat fill.
private val AccentBlueTop = Color(0xFF2A9BFF)
private val AccentBlueBottom = Color(0xFF0A6CFF)

val AccentGradient = Brush.verticalGradient(listOf(AccentBlueTop, AccentBlueBottom))

// The warning / destructive red used across dialogs and failed states.
val DangerRed = Color(0xFFFF3B30)

// Fixed-gray helpers that read acceptably on both light and dark surfaces.
val SecondaryText = Color(0xFF8E8E93)

// Hairline separators — far lighter than before so rows breathe (minimalist).
val Divider = Color(0x14888888)

// --- Avatar palette ------------------------------------------------------------
// Muted, gem-toned gradient pairs. A contact is mapped deterministically to one
// of these by name, so the same person always wears the same colour and the
// inbox looks composed rather than random.
private val AvatarGradients: List<Pair<Color, Color>> = listOf(
    Color(0xFF5B8DEF) to Color(0xFF2F6BD8),  // sapphire
    Color(0xFF34C759) to Color(0xFF1FA347),  // emerald
    Color(0xFFAF7BFF) to Color(0xFF7C4DFF),  // amethyst
    Color(0xFFFF9F45) to Color(0xFFF76B1C),  // amber
    Color(0xFFFF6B8B) to Color(0xFFE63972),  // rose
    Color(0xFF22C1C3) to Color(0xFF0F9DA0),  // teal
    Color(0xFFFFB259) to Color(0xFFE38B1E),  // honey
    Color(0xFF8E9BAE) to Color(0xFF5E6B7E),  // slate
)

/** Deterministic, evenly-distributed gradient for a given name/number. */
fun avatarGradient(key: String): Brush {
    val idx = (key.fold(0) { acc, c -> acc * 31 + c.code }).mod(AvatarGradients.size)
    val (top, bottom) = AvatarGradients[idx]
    return Brush.verticalGradient(listOf(top, bottom))
}

private val LightColors = lightColorScheme(
    primary = iMessageBlue,
    inversePrimary = iMessageBlue, // the snackbar's Undo, purple if left to Material
    onPrimary = Color.White,
    secondary = iMessageGreen,
    background = Color(0xFFFBFBFD), // also res/values/colors.xml
    onBackground = Color(0xFF0B0B0F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0B0B0F),
    surfaceVariant = Color(0xFFEDEDF1),
    onSurfaceVariant = Color(0xFF1B1B1F),
    error = DangerRed
)

private val DarkColors = darkColorScheme(
    primary = iMessageBlue,
    inversePrimary = iMessageBlue, // the snackbar's Undo, purple if left to Material
    onPrimary = Color.White,
    secondary = iMessageGreen,
    background = Color(0xFF000000), // also res/values-night/colors.xml
    onBackground = Color(0xFFF2F2F7),
    surface = Color(0xFF121214),
    onSurface = Color(0xFFF2F2F7),
    surfaceVariant = Color(0xFF1F1F22),
    onSurfaceVariant = Color(0xFFF2F2F7),
    error = DangerRed
)

// Tightened tracking and confident weights — the cheapest way to make a screen
// feel considered. Large titles get slightly negative letter-spacing (the look
// of editorial / premium apps); body text stays comfortable.
private val VeilTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.2).sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp
    )
)

@Composable
fun VeilTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = VeilTypography,
        content = content
    )
}
