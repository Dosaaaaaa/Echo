package com.veil.messages.ui

import com.veil.messages.data.Channel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Format {
    private val time = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val day = SimpleDateFormat("EEE", Locale.getDefault())
    private val date = SimpleDateFormat("MMM d", Locale.getDefault())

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

    fun fullTime(ms: Long): String = if (ms <= 0) "" else time.format(Date(ms))

    fun channelLabel(channel: Channel): String = when (channel) {
        Channel.SMS -> "SMS"
        Channel.LOCAL -> "Note"
    }
}
