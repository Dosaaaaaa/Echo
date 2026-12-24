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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Silver glass: every colour Echo draws with, once for the dark and once for the light.
 *
 * Silver has no colour of its own, only what it reflects, so what makes it read as metal and not
 * as grey is contrast along a slant: bright, dark, then bright again. Each list below is a
 * reflection in that sense.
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
    /** A pane of glass, top to bottom: its fill, and the thin edge that catches the light. */
    val sheen: List<Color>,
    val edge: List<Color>,
    /** What a bar lays over what it blurs: the page as lit, not [base], or it is a black slab. */
    val bar: Color,
    /** How much of [bar]. */
    val barTint: Float
)

/** Dark chrome: black steel with silver lying on it. */
internal val DarkChrome = EchoColors(
    base = Color(0xFF090A0C),
    field = Color(0xFF101215),
    card = Color(0xFF1A1C20),
    raised = Color(0xFF26292E),
    divider = Color(0xFF34383E),
    outline = Color(0xFFA9AFB8),
    text = Color(0xFFF7F8FA),
    muted = Color(0xFFCBCFD6),
    action = Color(0xFFE4E8EE),
    onAction = Color(0xFF0D0F12),
    positive = Color(0xFF9BE8C0),
    danger = Color(0xFFFFC2CB),
    sent = listOf(Color(0xFFFFFFFF), Color(0xFFAEB5BF), Color(0xFFE9ECF0), Color(0xFFC3C9D1)),
    glow = listOf(Color(0xFF353940), Color(0xFF24272C), Color(0xFF30343A)),
    sheen = listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.02f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.02f)),
    edge = listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.55f)),
    bar = Color(0xFF1E2125),
    barTint = 0.76f
)

/** Polished aluminium in daylight. What has been sent is gunmetal, since silver on silver is lost. */
internal val Aluminium = EchoColors(
    base = Color(0xFFDFE2E7),
    field = Color(0xFFF7F8FA),
    card = Color(0xFFF1F3F5),
    raised = Color(0xFFD9DDE2),
    divider = Color(0xFFC3C8CF),
    outline = Color(0xFF5E646D),
    text = Color(0xFF101215),
    muted = Color(0xFF3F444C),
    action = Color(0xFF2B323C),
    onAction = Color(0xFFFFFFFF),
    positive = Color(0xFF0C4E33),
    danger = Color(0xFF8A152B),
    sent = listOf(Color(0xFF5F6874), Color(0xFF2B313A), Color(0xFF4A525D), Color(0xFF353C46)),
    glow = listOf(Color(0xFFF9FAFB), Color(0xFFC6CBD2), Color(0xFFF1F3F5)),
    sheen = listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.40f)),
    edge = listOf(Color.White, Color(0xFF8D949E), Color(0xFFB4BAC2), Color.White),
    bar = Color(0xFFE6E9ED),
    barTint = 0.80f
)

private val LocalEchoColors = staticCompositionLocalOf { DarkChrome }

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

/** One surface's worth of [colors], as reflections on a slant. */
fun surfaceBrush(colors: List<Color>): Brush = Brush.linearGradient(colors)

/** What an avatar is filled with: silver, with only a trace of the contact's own colour. */
fun avatarFill(key: String): Brush =
    surfaceBrush(AvatarSilver.map { lerp(it, avatarColor(key), 0.20f) })

val BarFill: Color
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.bar

val BarTint: Float
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.barTint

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

internal val AvatarSilver =
    listOf(Color.White, Color(0xFFB2B8C1), Color(0xFFF1F3F5), Color(0xFFC5CAD2))

/** Initials on an avatar. */
val OnAvatar = Color(0xFF0A0D16)

/** Deterministic, evenly-distributed colour for a given name/number. */
fun avatarColor(key: String): Color =
    AvatarColors[key.fold(0) { acc, c -> acc * 31 + c.code }.mod(AvatarColors.size)]

/**
 * Material's roles, all of them that Echo's menus, dialogs, chips and snackbars read. A role left
 * out falls back to Material's own purple-grey, which beside the silver looks like a mistake.
 */
private fun EchoColors.toMaterial(dark: Boolean): ColorScheme {
    val other = if (dark) Aluminium else DarkChrome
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
    val colors = if (darkTheme) DarkChrome else Aluminium
    val scheme = remember(darkTheme) { colors.toMaterial(darkTheme) }
    CompositionLocalProvider(LocalEchoColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = VeilTypography, content = content)
    }
}
