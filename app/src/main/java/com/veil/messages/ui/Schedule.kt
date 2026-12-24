package com.veil.messages.ui

import android.text.format.DateFormat
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.ScheduledMessage
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.SecondaryText
import java.util.Calendar
import java.util.TimeZone

/** The times worth offering without a picker, as a label and the moment it means. */
internal fun quickTimes(now: Long): List<Pair<Int, Long>> {
    fun at(daysAhead: Int, hour: Int) = Calendar.getInstance().apply {
        timeInMillis = Format.startOfDay(now)
        add(Calendar.DAY_OF_YEAR, daysAhead)
        set(Calendar.HOUR_OF_DAY, hour)
    }.timeInMillis

    val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    return buildList {
        add(R.string.schedule_in_an_hour to now + 60 * 60 * 1000L)
        // Before six, "tomorrow morning" means the one after a night's sleep that has not
        // happened yet, and the calendar disagrees.
        if (hour < 6) add(R.string.schedule_this_morning to at(0, 8))
        if (hour < 17) add(R.string.schedule_this_evening to at(0, 18))
        if (hour >= 6) add(R.string.schedule_tomorrow_morning to at(1, 8))
    }
}

/**
 * A day from the date picker and a time from the clock, as a moment. The picker answers with
 * midnight UTC on the day chosen, which west of Greenwich is the evening before.
 */
internal fun momentOf(utcDay: Long, hour: Int, minute: Int): Long {
    val day = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcDay }
    return Calendar.getInstance().apply {
        clear()
        set(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH), hour, minute)
    }.timeInMillis
}

/** The day [ms] falls on here, the way the date picker writes days down. */
internal fun utcDayOf(ms: Long): Long {
    val here = Calendar.getInstance().apply { timeInMillis = ms }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(here.get(Calendar.YEAR), here.get(Calendar.MONTH), here.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

@Composable
private fun moment(ms: Long): String {
    val now = System.currentTimeMillis()
    val time = Format.fullTime(ms)
    return when (Format.daysAgo(ms, now)) {
        0 -> stringResource(R.string.schedule_today_at, time)
        -1 -> stringResource(R.string.schedule_tomorrow_at, time)
        else -> stringResource(R.string.schedule_day_at, Format.longDay(ms, now), time)
    }
}

/** Asks when. A few likely times first, then a day and an hour. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleDialog(onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val opened = remember { System.currentTimeMillis() }
    var choosingDay by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf<Long?>(null) }
    val chosen = day

    if (chosen != null) {
        val soon = remember { Calendar.getInstance().apply { timeInMillis = opened + 60 * 60 * 1000L } }
        val clock = rememberTimePickerState(
            soon.get(Calendar.HOUR_OF_DAY), soon.get(Calendar.MINUTE),
            DateFormat.is24HourFormat(LocalContext.current)
        )
        val at = momentOf(chosen, clock.hour, clock.minute)
        val past = at <= System.currentTimeMillis()
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.schedule_pick_time)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Typed rather than dialled: the clock face does not fit a phone on its side.
                    TimeInput(clock)
                    Text(
                        if (past) stringResource(R.string.schedule_past) else moment(at),
                        color = if (past) DangerRed else SecondaryText, fontSize = 14.sp
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !past, onClick = { onPick(at) }) { Text(stringResource(R.string.schedule_action)) }
            },
            dismissButton = { TextButton(onClick = { day = null }) { Text(stringResource(R.string.schedule_back)) } }
        )
    } else if (choosingDay) {
        val today = remember { utcDayOf(opened) }
        val dates = rememberDatePickerState(
            initialSelectedDateMillis = today,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today
            }
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(enabled = dates.selectedDateMillis != null, onClick = { day = dates.selectedDateMillis }) {
                    Text(stringResource(R.string.schedule_next))
                }
            },
            dismissButton = { TextButton(onClick = { choosingDay = false }) { Text(stringResource(R.string.schedule_back)) } }
        ) { DatePicker(dates, Modifier.verticalScroll(rememberScrollState())) }
    } else AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.schedule_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                quickTimes(opened).forEach { (label, at) ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(at) }.padding(vertical = 10.dp)) {
                        Text(stringResource(label), fontSize = 16.sp)
                        Text(moment(at), fontSize = 13.sp, color = SecondaryText)
                    }
                    HorizontalDivider(color = Divider)
                }
                SheetItem(stringResource(R.string.schedule_pick), Accent) { choosingDay = true }
                Text(stringResource(R.string.schedule_explained), fontSize = 13.sp, color = SecondaryText)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** A text that has not gone yet: an outline where the bubble will be, and when it goes. */
@Composable
fun ScheduledBubble(message: ScheduledMessage, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    val held = message.isHeld(System.currentTimeMillis())
    Column(
        modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp),
        horizontalAlignment = Alignment.End
    ) {
        Column(
            Modifier.clip(shape).clickable(onClick = onClick),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                message.body, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 300.dp)
                    .glass(shape, solid = MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, if (held) DangerRed else Accent, shape)
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            )
            Row(
                Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val color = if (held) DangerRed else SecondaryText
                Icon(Icons.Filled.Schedule, null, tint = color, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    when {
                        message.attempted -> stringResource(R.string.scheduled_unsure)
                        held -> stringResource(R.string.scheduled_missed)
                        else -> stringResource(R.string.scheduled_goes, moment(message.sendAt))
                    },
                    fontSize = 11.sp, color = color
                )
            }
        }
    }
}

/** What can be done with a text that has not gone. */
@Composable
fun ScheduledActions(
    message: ScheduledMessage,
    onSendNow: () -> Unit,
    onChangeTime: () -> Unit,
    /** Null while something else is half-typed, which this would overwrite. */
    onEdit: (() -> Unit)?,
    onCancelSend: () -> Unit,
    onDismiss: () -> Unit
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.scheduled_title)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (message.attempted) Text(
                stringResource(R.string.scheduled_unsure_explained), fontSize = 14.sp, color = SecondaryText
            )
            SheetItem(stringResource(R.string.scheduled_send_now), Accent, onSendNow)
            HorizontalDivider(color = Divider)
            SheetItem(stringResource(R.string.scheduled_change_time), onClick = onChangeTime)
            if (onEdit != null) {
                HorizontalDivider(color = Divider)
                SheetItem(stringResource(R.string.scheduled_edit), onClick = onEdit)
            }
            HorizontalDivider(color = Divider)
            SheetItem(stringResource(R.string.scheduled_cancel), DangerRed, onCancelSend)
        }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.schedule_close)) } }
)
