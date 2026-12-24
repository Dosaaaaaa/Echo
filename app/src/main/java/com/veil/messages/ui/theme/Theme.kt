package com.veil.messages.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.veil.messages.debug.SilverGlass

/**
 * Midnight Indigo: every colour Echo draws with, once for the dark and once for the light.
 *
 * These used to be plain constants shared by both, picked to be tolerable on either. The grey
 * for quiet text was about 3.2:1 on the light background, which is hard to read outdoors, and
 * white initials on the paler avatars were worse. PaletteTest now holds each pair that is drawn
 * together to its contrast target, so a prettier shade cannot quietly become an unreadable one.
 */
internal data class EchoColors(
    /** The page. Also in res/values[-night]/colors.xml, which paint it before Compose starts. */
    val base: Color,
    /** What typing happens on. Close to the page, so [outline] is what makes it a field. */
    val field: Color,
    /** A settings group or anything else that sits on the page. */
    val card: Color,
    /** One step above a card: incoming bubbles, keypad keys, dialogs, menus. */
    val raised: Color,
    val divider: Color,
    val outline: Color,
    val text: Color,
    val muted: Color,
    val action: Color,
    val onAction: Color,
    val positive: Color,
    val danger: Color,
    /** What has been sent, lit from above: the top of the fill and the bottom. */
    val sent: List<Color>,
    /** The three lights behind the page, at their brightest. */
    val glow: List<Color>,
    /** How far a contact's own colour is let into the page behind their thread. */
    val contactGlow: Float,
    /** A pane of glass, top to bottom: its fill, and the thin edge that catches the light. */
    val sheen: List<Color>,
    val edge: List<Color>,
    /** How much of the page's colour a bar lays over what it blurs. */
    val barTint: Float,
    /** Drawn as metal: reflections on a slant and a band of light across the page. Debug's demo only. */
    val metal: Boolean = false
)

internal val MidnightIndigo = EchoColors(
    base = Color(0xFF070A13),
    field = Color(0xFF0F121C),
    card = Color(0xFF181C25),
    raised = Color(0xFF222630),
    divider = Color(0xFF292E38),
    outline = Color(0xFF8A91A3),
    text = Color(0xFFF1F3F9),
    muted = Color(0xFFABAFBA),
    action = Color(0xFFA3B2FE),
    onAction = Color(0xFF0A0D16),
    positive = Color(0xFF56D298),
    danger = Color(0xFFF08C9E),
    sent = listOf(Color(0xFFC9B6FF), Color(0xFFA3B2FE)),
    glow = listOf(Color(0xFF1C2058), Color(0xFF2D164C), Color(0xFF08303C)),
    contactGlow = 0.19f,
    sheen = listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.04f)),
    edge = listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.07f)),
    barTint = 0.76f
)

/** The same indigo by day. The dark accents are pastels, which vanish on white, so each is deepened. */
internal val DaylightIndigo = EchoColors(
    base = Color(0xFFF6F7FC),
    field = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFE6E9F5),
    divider = Color(0xFFDDE0EC),
    outline = Color(0xFF6C7289),
    text = Color(0xFF12151F),
    muted = Color(0xFF4D5266),
    action = Color(0xFF3D4BB8),
    onAction = Color(0xFFFFFFFF),
    positive = Color(0xFF136341),
    danger = Color(0xFFA82039),
    sent = listOf(Color(0xFF6A4FC8), Color(0xFF4453C4)),
    glow = listOf(Color(0xFFDCE1FF), Color(0xFFEBDDFB), Color(0xFFD5F0F0)),
    contactGlow = 0.34f,
    sheen = listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.60f)),
    // White on white has no edge, so by day the lower one is a shadow instead of a light.
    edge = listOf(Color.White, Color(0xFF3D4BB8).copy(alpha = 0.24f)),
    barTint = 0.80f
)

private val LocalEchoColors = staticCompositionLocalOf { MidnightIndigo }

/** Anything that can be tapped, and the fill of what has been sent. */
val Accent: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.action

/** Text and icons on top of [Accent]: dark ink at night, white by day. */
val OnAccent: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.onAction

/** Reassurance: encrypted, private, finished. */
val Positive: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.positive

/** The warning and destructive colour used across dialogs and failed states. */
val DangerRed: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.danger

/** Quiet text: previews, timestamps, explanations. */
val SecondaryText: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.muted

/** Hairline separators. */
val Divider: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.divider

val FieldFill: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.field

/** The edge that makes a field findable when its fill is nearly the page's own colour. */
val FieldOutline: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.outline

/** The fill of an outgoing bubble. */
val SentFill: List<Color>
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.sent

val GlowColors: List<Color>
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.glow

val GlassSheen: List<Color>
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.sheen

val GlassEdge: List<Color>
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.edge

val Metal: Boolean
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.metal

/** One surface's worth of [colors]: lit from above, or on a slant if it is metal. */
@Composable
@ReadOnlyComposable
fun surfaceBrush(colors: List<Color>): Brush =
    if (Metal) Brush.linearGradient(colors) else Brush.verticalGradient(colors)

/** What an avatar is filled with. On metal it keeps only a trace of the contact's colour. */
@Composable
@ReadOnlyComposable
fun avatarFill(key: String): Brush {
    val own = avatarColor(key)
    return if (!Metal) SolidColor(own) else Brush.linearGradient(
        listOf(Color.White, Color(0xFFB2B8C1), Color(0xFFF1F3F5), Color(0xFFC5CAD2)).map { lerp(it, own, 0.20f) }
    )
}

val BarTint: Float
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.barTint

/** The light behind a thread: the contact's own colour, let into the page. */
@Composable
@ReadOnlyComposable
fun contactGlow(contact: Color): Color =
    LocalEchoColors.current.run { lerp(base, contact, contactGlow) }

// --- Avatar palette ------------------------------------------------------------
// A contact is mapped deterministically to one of these by name, so the same person always
// wears the same colour. All of them are light enough for dark initials, in either theme.
internal val AvatarColors: List<Color> = listOf(
    Color(0xFFF69D80),  // coral
    Color(0xFFE7A961),  // apricot
    Color(0xFFC6BA5E),  // olive
    Color(0xFF9CC779),  // leaf
    Color(0xFF52CFBA),  // teal
    Color(0xFF5CC6F1),  // sky
    Color(0xFF8BB9FE),  // cornflower
    Color(0xFFD0A2ED),  // lilac
)

/** Initials on an avatar. */
val OnAvatar = Color(0xFF0A0D16)

/** Deterministic, evenly-distributed colour for a given name/number. */
fun avatarColor(key: String): Color =
    AvatarColors[key.fold(0) { acc, c -> acc * 31 + c.code }.mod(AvatarColors.size)]

/**
 * Material's roles, all of them that Echo's menus, dialogs, chips and snackbars read. A role left
 * out falls back to Material's own purple-grey, which beside the indigo looks like a mistake.
 */
private fun EchoColors.toMaterial(dark: Boolean): ColorScheme {
    val other = if (dark) DaylightIndigo else MidnightIndigo
    val start = if (dark) darkColorScheme() else lightColorScheme()
    return start.copy(
        primary = action, onPrimary = onAction,
        primaryContainer = raised, onPrimaryContainer = text,
        secondary = action, onSecondary = onAction,
        secondaryContainer = raised, onSecondaryContainer = text,
        tertiary = positive, onTertiary = onAction,
        // The chosen half of a time picker's AM and PM.
        tertiaryContainer = action, onTertiaryContainer = onAction,
        background = base, onBackground = text,
        surface = card, onSurface = text,
        surfaceVariant = raised, onSurfaceVariant = text,
        // Elevation is told apart by the steps above, not by washing the accent over them.
        surfaceTint = card,
        surfaceContainerLowest = base, surfaceContainerLow = field, surfaceContainer = card,
        surfaceContainerHigh = card, surfaceContainerHighest = raised,
        outline = outline, outlineVariant = divider,
        error = danger, onError = onAction,
        // The snackbar is drawn in the opposite theme, its Undo included.
        inverseSurface = other.card, inverseOnSurface = other.text, inversePrimary = other.action
    )
}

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
    val colors = SilverGlass.colors(darkTheme) ?: if (darkTheme) MidnightIndigo else DaylightIndigo
    val scheme = remember(colors) { colors.toMaterial(darkTheme) }
    CompositionLocalProvider(LocalEchoColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = VeilTypography, content = content)
    }
}
