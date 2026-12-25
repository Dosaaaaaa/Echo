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
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerStrategy
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.veil.messages.ui.theme.BarFill
import com.veil.messages.ui.theme.BarTint
import com.veil.messages.ui.theme.FieldOutline
import com.veil.messages.ui.theme.GlassEdge
import com.veil.messages.ui.theme.GlassRim
import com.veil.messages.ui.theme.GlassSheen
import com.veil.messages.ui.theme.GlowColors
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

/** Whether the page is [Water], which then runs through the bars and the fields as well. */
val WATER = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

private val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** One tide for a whole screen, so a bar's water moves in step with the page's. */
private val LocalPhase = staticCompositionLocalOf<FloatState?> { null }

/**
 * The frame every screen is hung on: the glow at the back, the content over it, and bars that
 * let the glow through and the content not.
 */
@Composable
fun GlassScaffold(
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    val haze = rememberHazeState()
    val phase = glowPhase()
    CompositionLocalProvider(LocalHaze provides haze, LocalPhase provides phase) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = topBar, bottomBar = bottomBar, snackbarHost = snackbarHost
        ) { padding ->
            Box(if (GLASS) Modifier.fillMaxSize().hazeSource(haze) else Modifier.fillMaxSize()) {
                Glow()
                content(padding)
            }
        }
    }
}

/** What moves behind the page: [Water], or before Android 13 soft lights and two reflections. */
@Composable
fun Glow() {
    if (!GLASS) return
    val base = MaterialTheme.colorScheme.background
    val colors = GlowColors
    val phase = LocalPhase.current ?: glowPhase()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val water = remember { Water() }
        Canvas(Modifier.fillMaxSize().smallAndKept()) { with(water) { draw(phase.floatValue, colors) } }
        return
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(base)
        // Read here and nowhere else, so a step of the drift redraws this and recomposes nothing.
        val p = phase.floatValue
        val (a, b, c) = colors
        light(a, 0.15f + 0.12f * sin(p), 0.10f + 0.06f * cos(p), 0.95f)
        light(b, 0.95f + 0.10f * cos(p), 0.48f + 0.08f * sin(p), 0.85f)
        light(c, 0.20f + 0.14f * cos(p + 2f), 0.95f + 0.05f * sin(p + 2f), 0.90f)
        reflection(a, 0.32f + 0.20f * sin(p), 0.16f)
        reflection(c, 0.78f + 0.16f * cos(p), 0.09f)
    }
}

/**
 * Draws at a quarter of the size and stretches it, into a layer that is kept until the water itself
 * moves. The bars blur everything behind them, so a scroll redraws the page on every frame, and
 * working the ripples out again each time made one frame in five late. They are soft enough that
 * the smaller drawing cannot be told from the full one.
 */
private fun Modifier.smallAndKept(): Modifier = layout { measurable, constraints ->
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    val small = measurable.measure(Constraints.fixed((w + SHRINK - 1) / SHRINK, (h + SHRINK - 1) / SHRINK))
    layout(w, h) {
        small.placeWithLayer(0, 0) {
            scaleX = SHRINK.toFloat()
            scaleY = SHRINK.toFloat()
            transformOrigin = TransformOrigin(0f, 0f)
            compositingStrategy = CompositingStrategy.Offscreen
        }
    }
}

private const val SHRINK = 4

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

/** The rim that catches the light, and inside it the paler band that makes the glass look thick. */
@Composable
private fun Modifier.glassEdge(shape: Shape): Modifier =
    border(4.dp, surfaceBrush(GlassRim), shape).border(1.dp, surfaceBrush(GlassEdge), shape)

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
 * On [WATER] a bar is the page again, drawn over what scrolls under it: the same ripples in the
 * same places, so nothing shows where one ends and the other begins, and a message slipping under
 * the title simply fades out. Before Android 13 it is a blur, and the rest of this is about that.
 *
 * Lists run on underneath the bars, taking their height as [clearOfBars] padding, and the bar
 * blurs what scrolls there. The blur alone would not keep a title readable with a solid bubble
 * passing under it, so it is tinted with the page's own colour, as strongly as PaletteTest needs.
 *
 * A bar at the top melts into the page over its last [MELT] instead of ending in a line, so the
 * header reads as part of the page. That strip is under the bar's content, never behind it.
 *
 * [atFoot] is for a bar at the bottom of the screen, whose lit edge is its upper one.
 *
 * It also stops touches. With a list under the bar, a tap beside the title would otherwise go
 * straight through and open whichever thread had scrolled there.
 */
@Composable
fun Modifier.barBackdrop(atFoot: Boolean = false): Modifier {
    if (!GLASS) return background(MaterialTheme.colorScheme.background).pointerInput(Unit) {}
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        return waterOver(atFoot).pointerInput(Unit) {}
            .padding(top = if (atFoot) MELT_FOOT else 0.dp, bottom = if (atFoot) 0.dp else MELT)
    }
    if (!atFoot) {
        val melt = with(LocalDensity.current) { MELT.toPx() }
        return blurBehind(remember(melt) { MeltAway(melt) }).pointerInput(Unit) {}.padding(bottom = MELT)
    }
    val edge = FieldOutline.copy(alpha = 0.18f)
    return blurBehind().drawWithContent {
        drawContent()
        drawLine(edge, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
    }.pointerInput(Unit) {}
}

private val MELT = 20.dp

/** Shorter, because it is taken from the messages. */
private val MELT_FOOT = 12.dp

/** The page's own water over whatever is behind, fading out along the side that faces the content. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Modifier.waterOver(atFoot: Boolean): Modifier {
    val water = remember { Water() }
    val colors = GlowColors
    val phase = LocalPhase.current ?: glowPhase()
    var down by remember { mutableFloatStateOf(0f) }
    return onGloballyPositioned { down = it.positionInRoot().y }.drawWithCache {
        // Small and kept, for the reasons given at [smallAndKept].
        val layer = obtainGraphicsLayer().apply { compositingStrategy = LayerStrategy.Offscreen }
        val small = IntSize((size.width / SHRINK).toInt() + 1, (size.height / SHRINK).toInt() + 1)
        val melt = (if (atFoot) MELT_FOOT else MELT).toPx() / SHRINK
        val tall = size.height / SHRINK
        val fade =
            if (atFoot) Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, melt)
            else Brush.verticalGradient(listOf(Color.Black, Color.Transparent), tall - melt, tall)
        onDrawBehind {
            val p = phase.floatValue
            val from = down / SHRINK
            layer.record(size = small) {
                with(water) { draw(p, colors, from) }
                drawRect(fade, blendMode = BlendMode.DstIn)
            }
            clipRect { scale(SHRINK.toFloat(), Offset.Zero) { drawLayer(layer) } }
        }
    }
}

/** Whole, but for the last [melt] pixels of its height, over which it fades to nothing. */
private class MeltAway(private val melt: Float) : ShaderBrush() {
    override fun createShader(size: Size): Shader = LinearGradientShader(
        Offset(0f, (size.height - melt).coerceAtLeast(0f)), Offset(0f, size.height.coerceAtLeast(1f)),
        listOf(Color.Black, Color.Transparent)
    )
}

@Composable
private fun Modifier.blurBehind(fade: Brush? = null): Modifier {
    val base = BarFill
    // Outside a GlassScaffold there is nothing to blur, and see-through would be unreadable.
    val haze = LocalHaze.current ?: return background(base)
    val tint = base.copy(alpha = BarTint)
    val style = remember(base, tint) {
        HazeStyle(backgroundColor = base, tints = listOf(HazeTint(tint)), blurRadius = 24.dp, noiseFactor = 0f)
    }
    return hazeEffect(haze, style) { mask = fade }
}
