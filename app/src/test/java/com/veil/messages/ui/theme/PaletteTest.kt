package com.veil.messages.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every pair of colours Echo draws together, held to the contrast it needs: 4.5:1 for anything
 * read, 3:1 for the edge that makes a field findable.
 */
class PaletteTest {

    private val themes = mapOf("dark" to MidnightIndigo, "light" to DaylightIndigo)

    private fun ratio(front: Color, back: Color): Float {
        val a = front.compositeOver(back).luminance() + 0.05f
        val b = back.luminance() + 0.05f
        return maxOf(a, b) / minOf(a, b)
    }

    private fun check(what: String, front: Color, back: Color, least: Float) {
        val r = ratio(front, back)
        assertTrue("$what is %.2f:1, needs $least:1".format(r), r >= least)
    }

    @Test fun textReadsOnEverySurface() = themes.forEach { (name, c) ->
        val surfaces = mapOf("base" to c.base, "field" to c.field, "card" to c.card, "raised" to c.raised)
        surfaces.forEach { (where, back) ->
            check("$name text on $where", c.text, back, 4.5f)
            check("$name muted on $where", c.muted, back, 4.5f)
            check("$name action on $where", c.action, back, 4.5f)
            check("$name danger on $where", c.danger, back, 4.5f)
            check("$name positive on $where", c.positive, back, 4.5f)
        }
    }

    @Test fun whatSitsOnTheAccentReads() = themes.forEach { (name, c) ->
        check("$name ink on action", c.onAction, c.action, 4.5f)
        check("$name ink on danger", c.onAction, c.danger, 4.5f)
    }

    /**
     * The three places the accent is washed under text: a recipient chip on its card, a selected
     * message on the page with its time underneath, and an unread row.
     */
    @Test fun textReadsOnTheAccentsTint() = themes.forEach { (name, c) ->
        val chip = c.action.copy(alpha = 0.12f).compositeOver(c.card)
        check("$name recipient chip", c.action, chip, 4.5f)
        val selected = c.action.copy(alpha = 0.12f).compositeOver(c.base)
        check("$name time under a selected message", c.muted, selected, 4.5f)
        check("$name failure under a selected message", c.danger, selected, 4.5f)
        val unread = c.text.copy(alpha = 0.78f)
        check("$name unread preview", unread, c.action.copy(alpha = 0.06f).compositeOver(c.base), 4.5f)
    }

    @Test fun aFieldHasAVisibleEdge() = themes.forEach { (name, c) ->
        check("$name outline on base", c.outline, c.base, 3f)
        check("$name outline on field", c.outline, c.field, 3f)
    }

    @Test fun initialsReadOnEveryAvatar() = AvatarColors.forEach {
        check("initials on $it", OnAvatar, it, 4.5f)
    }
}
