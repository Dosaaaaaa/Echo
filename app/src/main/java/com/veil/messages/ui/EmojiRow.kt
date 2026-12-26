package com.veil.messages.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The ones people actually send. A full picker is a library and several hundred kilobytes, and
 * every keyboard already has one; this is for the reply that is only a thumbs up.
 */
private val EMOJI = listOf(
    "👍", "❤️", "😂", "🙏", "😊", "😍", "👌", "🎉", "😭", "😅", "🔥", "💯", "😘", "🥰", "😁", "🤔",
    "👏", "🙌", "💪", "🤝", "😢", "😡", "😮", "😴", "🤗", "😎", "🙄", "🤦", "🤷", "✅", "❌", "👋"
)

@Composable
fun RowScope.EmojiRow(onPick: (String) -> Unit) {
    LazyRow(Modifier.weight(1f).frosted(CircleShape), contentPadding = PaddingValues(horizontal = 6.dp)) {
        items(EMOJI) { emoji ->
            Box(Modifier.size(48.dp).clickable { onPick(emoji) }, contentAlignment = Alignment.Center) {
                Text(emoji, fontSize = 24.sp)
            }
        }
    }
}

/**
 * A quick reply put in the box, for the send button to send. Tapping one used to send it there and
 * then, from a row a few millimetres above where everyone taps to start typing.
 *
 * It takes the place of nothing but another of the [replies], which is someone changing their mind.
 * Words of their own stay, with the reply after them.
 */
internal fun TextFieldValue.withReply(reply: String, replies: List<String>): TextFieldValue {
    val typed = text.trim()
    val all = if (typed.isEmpty() || typed in replies) reply else "$typed $reply"
    return TextFieldValue(all, TextRange(all.length))
}

/** [text] typed at the cursor, over whatever is selected, leaving the cursor after it. */
internal fun TextFieldValue.typed(text: String): TextFieldValue {
    val at = selection.min
    return TextFieldValue(this.text.replaceRange(at, selection.max, text), TextRange(at + text.length))
}
