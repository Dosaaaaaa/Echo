package com.veil.messages.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.veil.messages.ui.theme.BarTint
import com.veil.messages.ui.theme.FieldOutline
import com.veil.messages.ui.theme.GlassEdge
import com.veil.messages.ui.theme.GlassSheen
import com.veil.messages.ui.theme.GlowColors
import com.veil.messages.ui.theme.Metal
import com.veil.messages.ui.theme.contactGlow
import com.veil.messages.ui.theme.surfaceBrush
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Whether this phone gets the glass look. Blurring what is behind something needs Android 12;
 * before that Echo keeps the solid panels, and leaves the glow out too, since an opaque bar laid
 * across a gradient only looks like a stripe.
 */
val GLASS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

private val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/**
 * The frame every screen is hung on: the glow at the back, the content over it, and bars that
 * blur both. [glow] is a contact's colour, for a thread; without one it is Echo's own three.
 */
@Composable
fun GlassScaffold(
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    glow: Color? = null,
    content: @Composable (PaddingValues) -> Unit
) {
    val haze = rememberHazeState()
    CompositionLocalProvider(LocalHaze provides haze) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = topBar, bottomBar = bottomBar, snackbarHost = snackbarHost
        ) { padding ->
            Box(if (GLASS) Modifier.fillMaxSize().hazeSource(haze) else Modifier.fillMaxSize()) {
                Glow(glow)
                content(padding)
            }
        }
    }
}

/** Three soft lights drifting behind the page. */
@Composable
fun Glow(contact: Color? = null) {
    if (!GLASS) return
    val base = MaterialTheme.colorScheme.background
    val metal = Metal
    // Silver stays silver: a contact's colour in it would only look like a stain.
    val colors = if (contact == null || metal) GlowColors else List(3) { contactGlow(contact) }
    // A thread fills from the bottom and hides its top corner under the header, so its first
    // light hangs lower, behind the bubbles.
    val top = if (contact == null) 0.10f else 0.30f
    val phase = glowPhase()
    Canvas(Modifier.fillMaxSize()) {
        drawRect(base)
        // Read here and nowhere else, so a step of the drift redraws this and recomposes nothing.
        val p = phase.floatValue
        val (a, b, c) = colors
        light(a, 0.15f + 0.12f * sin(p), top + 0.06f * cos(p), 0.95f)
        light(b, 0.95f + 0.10f * cos(p), 0.48f + 0.08f * sin(p), 0.85f)
        light(c, 0.20f + 0.14f * cos(p + 2f), 0.95f + 0.05f * sin(p + 2f), 0.90f)
        if (metal) { reflection(a, 0.32f + 0.20f * sin(p), 0.16f); reflection(c, 0.78f + 0.16f * cos(p), 0.09f) }
    }
}

private fun DrawScope.light(color: Color, x: Float, y: Float, r: Float) {
    val center = Offset(size.width * x, size.height * y)
    val radius = maxOf(size.width, size.height * 0.5f) * r
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius), radius, center)
}

/** A soft band of light lying slantwise across the page, as a window does in polished metal. */
private fun DrawScope.reflection(color: Color, at: Float, half: Float) {
    val clear = color.copy(alpha = 0f)
    drawRect(
        Brush.linearGradient(
            0f to clear, (at - half).coerceIn(0f, 1f) to clear, at.coerceIn(0f, 1f) to color.copy(alpha = 0.9f),
            (at + half).coerceIn(0f, 1f) to clear, 1f to clear,
            start = Offset.Zero, end = Offset(size.width, size.height * 0.8f)
        )
    )
}

private const val DRIFT_MS = 40_000L
private const val STEP_MS = 80L

/**
 * Where the drift has got to. It moves a fraction of a pixel at a time, so twelve steps a second
 * look the same as sixty and leave the battery alone, and it stops whenever Echo is not in front.
 * Taken off the clock rather than counted, so two screens crossfading agree on it.
 *
 * It stays still for someone who has asked their phone to remove animations. That is asked again
 * on every return, because the switch lives in the phone's settings, which means leaving Echo.
 */
@Composable
private fun glowPhase(): FloatState {
    val phase = remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (motionReduced(context)) awaitCancellation()
            while (true) {
                phase.floatValue = (SystemClock.uptimeMillis() % DRIFT_MS) / DRIFT_MS.toFloat() * 2f * PI.toFloat()
                delay(STEP_MS)
            }
        }
    }
    return phase
}

/** "Remove animations" in the phone's accessibility settings sets this scale to zero. */
internal fun motionReduced(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * A pane lying on the glow: a card, an incoming bubble, a key. It does not blur, because there is
 * nothing behind it but light that is already soft, and a blur per row would cost the scrolling
 * its smoothness for no visible difference. [solid] is what stands in for it before Android 12.
 */
@Composable
fun Modifier.glass(shape: Shape, solid: Color = MaterialTheme.colorScheme.surface): Modifier =
    if (!GLASS) clip(shape).background(solid)
    else clip(shape).background(surfaceBrush(GlassSheen)).glassEdge(shape)

/** The rim that catches the light. Metal's is a little thicker, or it is lost against the page. */
@Composable
private fun Modifier.glassEdge(shape: Shape): Modifier =
    border(if (Metal) 1.25.dp else 0.75.dp, surfaceBrush(GlassEdge), shape)

/** A pane that floats over things that scroll, and so has to blur them: the tab bar, a chip. */
@Composable
fun Modifier.frosted(shape: Shape): Modifier =
    if (!GLASS) clip(shape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    else clip(shape).blurBehind().glassEdge(shape)

/**
 * What a bar sits on, put once around the whole bar: the inbox's header and search field are
 * one bar, not two.
 *
 * Lists run on underneath the bars, taking their height as [clearOfBars] padding, and the bar
 * blurs what scrolls there. The blur alone would not keep a title readable with a solid bubble
 * passing under it, so it is tinted with the page's own colour, as strongly as PaletteTest needs.
 *
 * [atFoot] is for a bar at the bottom of the screen, whose lit edge is its upper one.
 *
 * It also stops touches. With a list under the bar, a tap beside the title would otherwise go
 * straight through and open whichever thread had scrolled there.
 */
@Composable
fun Modifier.barBackdrop(atFoot: Boolean = false): Modifier {
    val glass = if (GLASS) blurBehind() else background(MaterialTheme.colorScheme.background)
    val edge = if (GLASS) FieldOutline.copy(alpha = 0.35f) else Color.Transparent
    return glass.drawWithContent {
        drawContent()
        // The thin lit edge, along whichever side faces the content.
        val y = if (atFoot) 0f else size.height
        drawLine(edge, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
    }.pointerInput(Unit) {}
}

@Composable
private fun Modifier.blurBehind(): Modifier {
    val base = MaterialTheme.colorScheme.background
    // Outside a GlassScaffold there is nothing to blur, and see-through would be unreadable.
    val haze = LocalHaze.current ?: return background(base)
    val tint = base.copy(alpha = BarTint)
    val style = remember(base, tint) {
        HazeStyle(backgroundColor = base, tints = listOf(HazeTint(tint)), blurRadius = 24.dp, noiseFactor = 0f)
    }
    return hazeEffect(haze, style)
}
