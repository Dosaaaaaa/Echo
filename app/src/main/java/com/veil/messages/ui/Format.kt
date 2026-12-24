package com.veil.messages.ui

import com.veil.messages.data.Channel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object Format {
    // Rebuilt when the phone's language changes. Held in fields from the moment this class loaded,
    // they went on writing dates in the old language until Echo was restarted.
    private class Patterns(val locale: Locale) {
        val time = SimpleDateFormat("h:mm a", locale)
        val day = SimpleDateFormat("EEE", locale)
        val date = SimpleDateFormat("MMM d", locale)
    }
    private var patterns = Patterns(Locale.getDefault())
    private fun current(): Patterns {
        if (patterns.locale != Locale.getDefault()) patterns = Patterns(Locale.getDefault())
        return patterns
    }
    private val time get() = current().time
    private val day get() = current().day
    private val date get() = current().date

    fun stamp(ms: Long): String {
        if (ms <= 0) return ""
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = ms }
        return when {
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) &&
                now.get(Calendar.YEAR) == then.get(Calendar.YEAR) -> time.format(Date(ms))
            now.timeInMillis - ms < 7L * 24 * 3600 * 1000 -> day.format(Date(ms))
            else -> date.format(Date(ms))
        }
    }

    /** Midnight at the start of the day [ms] falls in, by the phone's own calendar. */
    fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Whole days from [ms] to [now], counted in midnights: 0 is today, 1 is yesterday. */
    fun daysAgo(ms: Long, now: Long): Int =
        // Rounded, because a day on which the clocks change is 23 or 25 hours long.
        ((startOfDay(now) - startOfDay(ms)) / 86_400_000.0).roundToInt()

    /** The date over a day's messages, once "today" and "yesterday" no longer say it. */
    fun longDay(ms: Long, now: Long): String {
        val sameYear = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR) ==
            Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
        return SimpleDateFormat(if (sameYear) "EEE, d MMM" else "d MMM yyyy", Locale.getDefault()).format(Date(ms))
    }

    fun fullTime(ms: Long): String = if (ms <= 0) "" else time.format(Date(ms))

    /** To the second, for the one place that is asked exactly when. */
    fun exact(ms: Long): String =
        if (ms <= 0) "" else SimpleDateFormat("EEE, d MMM yyyy, h:mm:ss a", Locale.getDefault()).format(Date(ms))

    fun channelLabel(channel: Channel): String = when (channel) {
        Channel.SMS -> "SMS"
        Channel.LOCAL -> "Note"
    }
}
