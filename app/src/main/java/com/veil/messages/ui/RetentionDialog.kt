package com.veil.messages.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.KeepFor
import com.veil.messages.data.Retention
import com.veil.messages.data.RetentionPolicy
import com.veil.messages.data.Trash
import com.veil.messages.ui.theme.DangerRed
import com.veil.messages.ui.theme.SecondaryText

@Composable
internal fun keepForLabel(keep: KeepFor): String = stringResource(
    when (keep) {
        KeepFor.FOREVER -> R.string.retention_never
        KeepFor.MONTH -> R.string.retention_month
        KeepFor.YEAR -> R.string.retention_year
    }
)

/**
 * How long to keep messages: everywhere, or in one thread when [conversationId] is given.
 *
 * It says how many would go the moment Save is pressed, because the first use of this is on
 * years of messages and "after 30 days" does not sound like most of them.
 */
@Composable
fun RetentionDialog(
    policy: RetentionPolicy,
    conversationId: String? = null,
    onSave: (KeepFor?) -> Unit,
    onDismiss: () -> Unit
) {
    // Null is "the same as everywhere", which only a thread can choose.
    var choice by remember {
        mutableStateOf(
            if (conversationId == null) KeepFor.of(policy.everywhere) else policy.ownChoice(conversationId)
        )
    }
    val going = remember(choice) {
        val chosen = if (conversationId == null) policy.withEverywhere(choice ?: KeepFor.FOREVER)
        else policy.withThread(conversationId, choice)
        Retention.dueNow(chosen).filterKeys { conversationId == null || it == conversationId }.values.sumOf { it.size }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.retention_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (conversationId != null) {
                    val everywhere = keepForLabel(KeepFor.of(policy.everywhere))
                    Choice(stringResource(R.string.retention_same, everywhere), choice == null) { choice = null }
                }
                KeepFor.entries.forEach { keep ->
                    Choice(keepForLabel(keep), choice == keep) { choice = keep }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    pluralStringResource(R.plurals.retention_explained, Trash.KEEP_DAYS, Trash.KEEP_DAYS),
                    fontSize = 13.sp, color = SecondaryText, lineHeight = 18.sp
                )
                if (going > 0) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        pluralStringResource(R.plurals.retention_going_now, going, going),
                        fontSize = 13.sp, color = DangerRed, lineHeight = 18.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(choice) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onSelect), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onSelect)
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 15.sp)
    }
}
