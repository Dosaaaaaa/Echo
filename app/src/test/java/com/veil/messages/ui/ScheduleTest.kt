package com.veil.messages.ui

import com.veil.messages.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The moments the schedule dialog offers and builds. */
class ScheduleTest {

    private val home = TimeZone.getDefault()
    @After fun backHome() = TimeZone.setDefault(home)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) =
        Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    @Test fun aPickedDayIsThatDayOnEitherSideOfGreenwich() {
        listOf("Pacific/Honolulu", "Asia/Kolkata", "Pacific/Kiritimati", "UTC").forEach { zone ->
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            val day = utcDayOf(at(2026, 12, 28, 23, 30))
            assertEquals(zone, at(2026, 12, 28, 8, 5), momentOf(day, 8, 5))
        }
    }

    @Test fun morningIsEightEvenWhenTheClocksChangeOvernight() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
        val offered = quickTimes(at(2026, 3, 28, 20)).toMap()
        assertEquals(at(2026, 3, 29, 8), offered[R.string.schedule_tomorrow_morning])
    }

    @Test fun afterMidnightTheNextMorningIsToday() {
        val offered = quickTimes(at(2026, 12, 28, 1)).toMap()
        assertEquals(at(2026, 12, 28, 8), offered[R.string.schedule_this_morning])
        assertTrue(R.string.schedule_tomorrow_morning !in offered)
    }

    @Test fun nothingOfferedHasAlreadyPassed() = (0..23).forEach { hour ->
        val now = at(2026, 12, 31, hour, 59)
        assertTrue("at $hour", quickTimes(now).all { it.second > now })
    }
}
