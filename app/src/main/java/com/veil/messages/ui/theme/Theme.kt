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
import androidx.compose.ui.unit.em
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
    /** The water behind the page: its light at the brightest, its depths, and what lies between. */
    val glow: List<Color>,
    /** A pane of glass, top to bottom: its fill, and the thin edge that catches the light. */
    val sheen: List<Color>,
    val edge: List<Color>,
    /** The softer light just inside [edge], which gives a pane its thickness. */
    val rim: List<Color>,
    /** What a bar lays over what it blurs: the page as lit, not [base], or it is a black slab. */
    val bar: Color,
    /** How much of [bar]. */
    val barTint: Float
)

/** Night water: clear white glass over a dark, slowly moving pool. */
internal val NightWater = EchoColors(
    base = Color(0xFF0D1013),
    field = Color(0xFF14181C),
    card = Color(0xFF20252B),
    raised = Color(0xFF2C3239),
    divider = Color(0xFF3B424A),
    outline = Color(0xFFB4BBC5),
    text = Color(0xFFFCFDFE),
    muted = Color(0xFFD8DDE4),
    action = Color(0xFFF1F5FA),
    onAction = Color(0xFF0D1013),
    positive = Color(0xFFA9F0CB),
    danger = Color(0xFFFFD0D7),
    sent = listOf(Color(0xFFFFFFFF), Color(0xFFD3DBE4), Color(0xFFF7F9FB), Color(0xFFDFE5EC)),
    glow = listOf(Color(0xFF2F373F), Color(0xFF13171B), Color(0xFF20262C)),
    sheen = listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.07f)),
    edge = listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.70f)),
    rim = listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.02f), Color.White.copy(alpha = 0.12f)),
    bar = Color(0xFF23282E),
    barTint = 0.76f
)

/** The same water by day, nearly white. What has been sent is slate, since white on white is lost. */
internal val DayWater = EchoColors(
    base = Color(0xFFEFF3F7),
    field = Color(0xFFFFFFFF),
    card = Color(0xFFFAFBFD),
    raised = Color(0xFFE5EAF0),
    divider = Color(0xFFD0D7DF),
    outline = Color(0xFF656E7A),
    text = Color(0xFF0F1317),
    muted = Color(0xFF424A54),
    action = Color(0xFF2C3744),
    onAction = Color(0xFFFFFFFF),
    positive = Color(0xFF0C5236),
    danger = Color(0xFF93182F),
    sent = listOf(Color(0xFF6A7785), Color(0xFF3F4B59), Color(0xFF586573), Color(0xFF465260)),
    glow = listOf(Color(0xFFFFFFFF), Color(0xFFD5DEE7), Color(0xFFEDF2F7)),
    sheen = listOf(Color.White.copy(alpha = 0.72f), Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.56f), Color.White.copy(alpha = 0.40f)),
    edge = listOf(Color.White, Color(0xFFBAC5D0), Color(0xFFD6DEE6), Color.White),
    rim = listOf(Color.White.copy(alpha = 0.90f), Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.80f)),
    bar = Color(0xFFF1F5F9),
    barTint = 0.80f
)

private val LocalEchoColors = staticCompositionLocalOf { NightWater }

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

val GlassRim: List<Color>
    @Composable @ReadOnlyComposable get() = LocalEchoColors.current.rim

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
    val other = if (dark) DayWater else NightWater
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

/**
 * How far apart the lines of a message sit, for whatever size it is written at. The body text's own
 * 21 sp is right at Normal, but it stayed 21 sp at Largest, where the letters are 22.
 */
val MessageLineHeight = (21f / 16f).em

@Composable
fun VeilTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) NightWater else DayWater
    val scheme = remember(darkTheme) { colors.toMaterial(darkTheme) }
    CompositionLocalProvider(LocalEchoColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = VeilTypography, content = content)
    }
}
