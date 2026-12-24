package com.veil.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.data.Message
import com.veil.messages.data.MsgStatus
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.Divider
import com.veil.messages.ui.theme.SecondaryText
import com.veil.messages.util.SmsLength

/**
 * Reactions, on a network that has none.
 *
 * A text message cannot carry a reaction, so phones write it out: an iPhone sends
 * `Liked “See you at 8”` as an ordinary text. Echo reads that convention and draws the badge it
 * describes, and writes the same words when someone reacts here.
 *
 * **Nothing about the archive changes.** A reaction is stored as the text it is, and turned into a
 * badge only when a thread is drawn. Anything not understood, or quoting something that is not in
 * the thread, is shown as the text it arrived as. So is one that failed to send, because the
 * bubble is where the retry lives. The rule is that a text leaves the screen only when a badge has
 * taken its place.
 */
enum class Tapback(val emoji: String, val verb: String, val noun: String) {
    LIKE("👍", "Liked", "a like"),
    LOVE("❤️", "Loved", "a heart"),
    LAUGH("😂", "Laughed at", "a laugh"),
    EMPHASIZE("‼️", "Emphasized", "an exclamation"),
    QUESTION("❓", "Questioned", "a question mark"),
    DISLIKE("👎", "Disliked", "a dislike")
}

/** A text that turned out to be a reaction, and the words it quotes. */
internal data class ParsedReaction(val emoji: String, val quote: String, val removed: Boolean)

private const val QUOTED = "[“\"](.+)[”\"]$"
private val ADDED = Regex("^(${Tapback.entries.joinToString("|") { it.verb }}) $QUOTED", RegexOption.DOT_MATCHES_ALL)
private val REMOVED = Regex("^Removed (.+?) from $QUOTED", RegexOption.DOT_MATCHES_ALL)

/** What newer iPhones write for any other emoji, and what Google Messages writes for all of them. */
private val ADDED_EMOJI = Regex("^(?:Reacted )?(\\S+) to $QUOTED", RegexOption.DOT_MATCHES_ALL)

/** Reads [body] as a reaction, or null if it is just something someone said. */
internal fun parseReaction(body: String): ParsedReaction? {
    // Google Messages pads its emoji with these. The joiner inside an emoji is not one of them.
    val text = body.filterNot { it == '\u200A' || it == '\u200B' || it == '\u2060' }.trim()
    ADDED.find(text)?.let { m ->
        return ParsedReaction(Tapback.entries.first { it.verb == m.groupValues[1] }.emoji, m.groupValues[2], false)
    }
    REMOVED.find(text)?.let { m ->
        val what = m.groupValues[1]
        val emoji = Tapback.entries.firstOrNull { it.noun == what }?.emoji
            ?: what.removePrefix("a ").removePrefix("an ").takeIf(::isEmoji)
        return emoji?.let { ParsedReaction(it, m.groupValues[2], true) }
    }
    ADDED_EMOJI.find(text)?.let { m ->
        if (isEmoji(m.groupValues[1])) return ParsedReaction(m.groupValues[1], m.groupValues[2], false)
    }
    return null
}

/** Near enough: short, holds no letters or digits, and holds something no keyboard row does. */
private fun isEmoji(s: String): Boolean =
    s.length in 1..16 && s.none { it.isLetterOrDigit() } && s.any { it.code >= 0x2100 }

/**
 * The text that says [tapback] about [body], or takes it back.
 *
 * Always one message long, because nobody expects a thumbs up to be billed as three: a long quote
 * is cut short. The quotation marks are the plain ones for the same reason. Curly ones are outside
 * the text-message alphabet, and would drop the limit from 160 characters to 70.
 */
internal fun reactionText(tapback: Tapback, body: String, remove: Boolean = false): String {
    val lead = if (remove) "Removed ${tapback.noun} from" else tapback.verb
    val whole = body.trim()
    var quote = whole.take(160)
    while (true) {
        val text = "$lead \"$quote${if (quote.length < whole.length) CUT else ""}\""
        if (quote.length <= 1 || SmsLength.of(text).parts == 1) return text
        quote = quote.dropLast(1)
        // Half an emoji would arrive as a box.
        if (quote.last().isHighSurrogate()) quote = quote.dropLast(1)
    }
}

private const val CUT = "..."

/** Fewer characters than this before a cut could be the start of almost anything. */
private const val LEAST_CUT = 8

/** How far apart the phone's clock and the network's may be about which text came first. */
private const val CLOCK_SLACK = 5 * 60 * 1000L

/** The reactions on one message: at most one from each side, and every text they came from. */
data class Reactions(val theirs: String? = null, val yours: String? = null, val texts: Set<String> = emptySet())

/** A thread as it is drawn: [shown] without the reactions, and [on] each message by its id. */
internal data class ReadThread(val shown: List<Message>, val on: Map<String, Reactions>)

/** Lifts the reactions out of [messages], which are in order, oldest first. */
internal fun readReactions(messages: List<Message>): ReadThread {
    val parsed = messages.filter { it.status != MsgStatus.FAILED }
        .mapNotNull { m -> parseReaction(m.body)?.let { m to it } }
    if (parsed.isEmpty()) return ReadThread(messages, emptyMap())

    val reactionIds = parsed.map { it.first.id }.toSet()
    val on = mutableMapOf<String, Reactions>()
    val folded = mutableSetOf<String>()
    for ((text, reaction) in parsed) {
        val target = quoted(messages, reaction.quote, text, reactionIds) ?: continue
        val before = on[target.id] ?: Reactions()
        // Taking back what is not there says something Echo cannot show, so it stays a text.
        if (reaction.removed && (if (text.incoming) before.theirs else before.yours) == null) continue
        val emoji = reaction.emoji.takeIf { !reaction.removed }
        on[target.id] = (if (text.incoming) before.copy(theirs = emoji) else before.copy(yours = emoji))
            .copy(texts = before.texts + text.id)
        folded += text.id
    }
    return ReadThread(messages.filterNot { it.id in folded }, on)
}

/**
 * The message a reaction means: the newest one saying exactly that, or starting that way if the
 * quote was cut. The words are all there is to go on, so of two that match, the other side's wins:
 * people react to each other more than to themselves.
 */
private fun quoted(messages: List<Message>, quote: String, reaction: Message, reactionIds: Set<String>): Message? {
    val candidates = messages.filter {
        it.id !in reactionIds && it.timestamp <= reaction.timestamp + CLOCK_SLACK
    }
    fun newest(matches: (String) -> Boolean): Message? {
        val found = candidates.filter { matches(it.body.trim()) }
        return found.lastOrNull { it.incoming != reaction.incoming } ?: found.lastOrNull()
    }
    val said = quote.trim()
    newest { it == said }?.let { return it }
    val start = listOf(CUT, "…").firstOrNull { said.endsWith(it) }?.let { said.removeSuffix(it).trimEnd() }
    return if (start == null || start.length < LEAST_CUT) null else newest { it.startsWith(start) }
}

/** The badge on a bubble's edge. Solid, so it reads the same over glass, a fill and the glow. */
@Composable
fun ReactionBadge(reactions: Reactions, modifier: Modifier = Modifier) {
    val said = listOfNotNull(
        reactions.theirs?.let { stringResource(R.string.reaction_theirs, it) },
        reactions.yours?.let { stringResource(R.string.reaction_yours, it) }
    ).joinToString()
    Text(
        listOfNotNull(reactions.theirs, reactions.yours).distinct().joinToString(" "),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, if (reactions.yours != null) Accent else Divider, CircleShape)
            .clearAndSetSemantics { contentDescription = said }
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

/**
 * The six reactions, at the top of a message's sheet, with the text each one sends spelled out:
 * it costs a message and they will read it, and neither is what a reaction usually means.
 */
@Composable
fun ReactionPicker(yours: String?, onPick: (Tapback, remove: Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Tapback.entries.forEach { tapback ->
            val chosen = tapback.emoji == yours
            val label = stringResource(if (chosen) R.string.reaction_take_back else R.string.reaction_react, tapback.emoji)
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .background(if (chosen) Accent.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surface)
                    .clickable { onPick(tapback, chosen) }
                    .semantics { contentDescription = label; selected = chosen },
                contentAlignment = Alignment.Center
            ) { Text(tapback.emoji, fontSize = 24.sp, modifier = Modifier.clearAndSetSemantics {}) }
        }
    }
    Text(
        stringResource(if (yours == null) R.string.reaction_explained else R.string.reaction_explained_again),
        fontSize = 13.sp, color = SecondaryText, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
    )
}
