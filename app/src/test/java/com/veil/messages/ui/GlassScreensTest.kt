package com.veil.messages.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The arithmetic behind the inbox's Today and Earlier, a thread's day pills, and the emoji row. */
class GlassScreensTest {

    private val home = TimeZone.getDefault()
    @Before fun awayFromHome() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
    @After fun backHome() = TimeZone.setDefault(home)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) =
        Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    @Test fun aDayTurnsAtMidnightAndNotAfterTwentyFourHours() {
        val now = at(2026, 12, 24, 0, 5)
        assertEquals(0, Format.daysAgo(at(2026, 12, 24, 0, 0), now))
        assertEquals(1, Format.daysAgo(at(2026, 12, 23, 23, 59), now))
        assertEquals(2, Format.daysAgo(at(2026, 12, 22, 23, 59), now))
    }

    @Test fun theClocksChangingDoesNotLoseOrGainADay() {
        // 29 March 2026 is 23 hours long in London, and 25 October 25.
        assertEquals(1, Format.daysAgo(at(2026, 3, 29, 12), at(2026, 3, 30, 9)))
        assertEquals(1, Format.daysAgo(at(2026, 3, 28, 12), at(2026, 3, 29, 9)))
        assertEquals(1, Format.daysAgo(at(2026, 10, 25, 12), at(2026, 10, 26, 9)))
        assertEquals(2, Format.daysAgo(at(2026, 10, 24, 12), at(2026, 10, 26, 9)))
    }

    @Test fun theYearTurningIsStillYesterday() =
        assertEquals(1, Format.daysAgo(at(2026, 12, 31, 23), at(2027, 1, 1, 1)))

    @Test fun anEmojiGoesInAtTheCursor() {
        val typed = TextFieldValue("see you", TextRange(3)).typed("👍")
        assertEquals("see👍 you", typed.text)
        assertEquals(TextRange(5), typed.selection)
    }

    @Test fun anEmojiReplacesWhatIsSelectedWhicheverWayItWasDragged() {
        assertEquals("👍 you", TextFieldValue("see you", TextRange(3, 0)).typed("👍").text)
        assertEquals("👍", TextFieldValue("", TextRange.Zero).typed("👍").text)
    }

    private val replies = listOf("On my way", "Okay, thanks!")
    private fun box(text: String) = TextFieldValue(text, TextRange(text.length))

    @Test fun aQuickReplyFillsAnEmptyBoxAndLeavesTheCursorAfterIt() {
        val filled = box("").withReply("On my way", replies)
        assertEquals("On my way", filled.text)
        assertEquals(TextRange(9), filled.selection)
        assertEquals("On my way", box("  \n").withReply("On my way", replies).text)
    }

    @Test fun anotherQuickReplyTakesThePlaceOfTheFirst() {
        val first = box("").withReply("On my way", replies)
        assertEquals("Okay, thanks!", first.withReply("Okay, thanks!", replies).text)
        assertEquals("tapped twice", "On my way", first.withReply("On my way", replies).text)
    }

    @Test fun aQuickReplyNeverTakesThePlaceOfTheirOwnWords() {
        assertEquals("Sorry! On my way", box("Sorry! ").withReply("On my way", replies).text)
        assertEquals("On my way now Okay, thanks!", box("On my way now").withReply("Okay, thanks!", replies).text)
        val midWord = TextFieldValue("Sorry!", TextRange(2)).withReply("On my way", replies)
        assertEquals("the cursor goes to the end, wherever it was", TextRange(midWord.text.length), midWord.selection)
    }
}
