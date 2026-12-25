package com.veil.messages.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb

/**
 * The page as shallow water: light bent by a slow swell and gathered into bright, soft-edged
 * ripples. What makes glass read as wet is something moving and curved behind it, which straight
 * bands of light cannot give.
 *
 * Every colour it can make lies between the ones it is handed, which is what lets PaletteTest
 * promise that text reads on all of it. Needs Android 13; older phones keep [Glow]'s drifting lights.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class Water {
    private val shader = RuntimeShader(SOURCE)

    /**
     * [phase] runs from 0 to 2π and starts again. Only whole multiples of it are used, so it never
     * jumps. [down] is how far below the top of the page this piece of it starts.
     */
    fun DrawScope.draw(phase: Float, colors: List<Color>, down: Float = 0f) {
        val (bright, deep, mid) = colors
        shader.setFloatUniform("down", down)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("t", phase)
        shader.setColorUniform("deep", deep.toArgb())
        shader.setColorUniform("mid", mid.toArgb())
        shader.setColorUniform("bright", bright.toArgb())
        drawRect(ShaderBrush(shader))
    }

    private companion object {
        const val SOURCE = """
            uniform float2 size;
            uniform float t;
            uniform float down;
            layout(color) uniform half4 deep;
            layout(color) uniform half4 mid;
            layout(color) uniform half4 bright;

            half4 main(float2 at) {
                float2 p = (at + float2(0.0, down)) / size.x * 2.6;
                // The swell: each pass bends the one before it, so no two ripples run alike.
                p += 0.55 * float2(sin(p.y * 1.3 + t), cos(p.x * 1.1 - t));
                p += 0.32 * float2(sin(p.y * 2.3 - 2.0 * t + 1.7), cos(p.x * 2.1 + t + 0.6));
                p += 0.17 * float2(sin(p.y * 4.1 + 2.0 * t), cos(p.x * 3.7 - 2.0 * t + 2.2));
                float swell = 0.5 + 0.5 * sin(p.x * 1.2 + p.y * 0.9);
                // Where two bent waves cross, the light gathers.
                float crest = 1.0 - abs(sin(p.x * 1.7 + 0.6 * p.y));
                float cross = 1.0 - abs(sin(p.y * 1.5 - 0.7 * p.x + 1.0));
                float light = pow(crest, 5.0) * 0.65 + pow(cross, 6.0) * 0.55;
                half4 water = mix(deep, mid, half(swell));
                return mix(water, bright, half(clamp(light, 0.0, 1.0)));
            }
        """
    }
}
