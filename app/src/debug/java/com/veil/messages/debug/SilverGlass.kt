package com.veil.messages.debug

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.veil.messages.ui.theme.DaylightIndigo
import com.veil.messages.ui.theme.EchoColors
import com.veil.messages.ui.theme.MidnightIndigo

/**
 * A look being tried on, in debug builds only: polished silver under glass. Release has a twin of
 * this that offers nothing, so none of it ships.
 *
 * Silver has no colour of its own, only what it reflects, so what makes it read as metal and not
 * as grey is contrast along a slant: bright, dark, then bright again. Every list here is a
 * reflection in that sense, and PaletteTest holds all of it to the same targets as the real look.
 */
internal object SilverGlass {

    /** Off again puts Midnight Indigo back, to compare. Comes back on with the next launch. */
    var on by mutableStateOf(true)

    fun colors(dark: Boolean): EchoColors? = if (!on) null else if (dark) night else day

    private fun white(alpha: Float) = Color.White.copy(alpha = alpha)

    /** Dark chrome: black steel with silver lying on it. */
    private val night = MidnightIndigo.copy(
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
        contactGlow = 0f,
        sheen = listOf(white(.13f), white(.02f), white(.10f), white(.02f)),
        edge = listOf(white(.85f), white(.14f), white(.08f), white(.55f)),
        metal = true
    )

    /** Polished aluminium in daylight. */
    private val day = DaylightIndigo.copy(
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
        contactGlow = 0f,
        sheen = listOf(white(.92f), white(.35f), white(.75f), white(.40f)),
        edge = listOf(Color.White, Color(0xFF8D949E), Color(0xFFB4BAC2), Color.White),
        metal = true
    )
}
