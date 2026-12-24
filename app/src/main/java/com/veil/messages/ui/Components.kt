package com.veil.messages.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.FieldFill
import com.veil.messages.ui.theme.FieldOutline
import com.veil.messages.ui.theme.OnAccent
import com.veil.messages.ui.theme.SecondaryText

/**
 * The single header used across every screen so the app reads as one considered
 * product rather than a patchwork. It renders an iOS-style large title with an
 * optional quiet subtitle, a back affordance, and trailing actions — all aligned
 * to a shared grid so navigating between screens feels seamless.
 */
@Composable
fun AppHeader(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = SecondaryText,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(modifier.statusBarsPadding()) {
        if (onBack != null) {
            // Pushed screens: a slim strip carries the back affordance (left) and any
            // action icons (right), with the large title anchored just below it.
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Accent)
                }
                Spacer(Modifier.weight(1f))
                actions()
            }
            HeaderTitle(
                title, subtitle, subtitleColor,
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 12.dp)
            )
        } else {
            // Root screens: the large title and its action icons share a single row —
            // no lonely top strip, no odd gap above the title.
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeaderTitle(title, subtitle, subtitleColor, Modifier.weight(1f))
                actions()
            }
        }
    }
}

/**
 * What a bar sits on, put once around the whole bar: the inbox's header and search field are
 * one bar, not two.
 *
 * Lists used to stop at the edge of their bars. They now run on underneath, taking the bars'
 * height as [clearOfBars] padding, so a bar has to hide what scrolls beneath it — for now with
 * the screen's own background, which looks exactly as before. The glass look replaces this and
 * nothing else.
 *
 * It also stops touches. With a list under the bar, a tap beside the title would otherwise go
 * straight through and open whichever thread had scrolled there.
 */
@Composable
fun Modifier.barBackdrop(): Modifier = this
    .background(MaterialTheme.colorScheme.background)
    .pointerInput(Unit) {}

/** Rounds a text field and draws the outline that sets it apart from the page. */
@Composable
fun Modifier.fieldEdge(shape: Shape): Modifier = clip(shape).border(1.dp, FieldOutline, shape)

/**
 * A Scaffold's padding handed to a list as its contentPadding, where it used to be applied
 * around the list: the list now fills the screen, and only its first and last items rest clear
 * of the bars. [top] and [bottom] are the list's own breathing room on top of that.
 */
@Composable
fun PaddingValues.clearOfBars(top: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        top = calculateTopPadding() + top,
        end = calculateEndPadding(direction),
        bottom = calculateBottomPadding() + bottom
    )
}

/** The large title with its optional quiet subtitle — shared by both header layouts. */
@Composable
private fun HeaderTitle(
    title: String,
    subtitle: String?,
    subtitleColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 13.sp,
                color = subtitleColor,
                fontWeight = if (subtitleColor == SecondaryText) FontWeight.Normal else FontWeight.Medium
            )
        }
    }
}

/**
 * The shared search field — a single rounded pill that sits just under the large title on
 * the inbox and the address book, so "find a person" is the same gesture wherever you are.
 * A clear button appears once there is something to clear.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .fieldEdge(RoundedCornerShape(14.dp)),
        placeholder = { Text(placeholder, color = SecondaryText, fontSize = 15.sp) },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontSize = 15.sp),
        leadingIcon = {
            Icon(Icons.Filled.Search, null, tint = SecondaryText, modifier = Modifier.size(20.dp))
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Filled.Close, "Clear search", tint = SecondaryText, modifier = Modifier.size(18.dp))
                }
            }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = FieldFill,
            unfocusedContainerColor = FieldFill,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent
        )
    )
}

/**
 * The quiet uppercase label that separates a list into groups — "Pinned" above the
 * favourites, "All messages" below them.
 */
@Composable
fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp,
        letterSpacing = 0.7.sp,
        fontWeight = FontWeight.SemiBold,
        color = SecondaryText,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp)
    )
}

/**
 * A grouped settings surface. Related rows sit together on a single rounded,
 * lightly-raised card — the pattern that separates a "settings form" from a
 * finished app. An optional caption sits quietly above the card.
 */
@Composable
fun SettingsGroup(
    caption: String? = null,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        if (caption != null) {
            Text(
                caption.uppercase(),
                fontSize = 12.sp,
                letterSpacing = 0.6.sp,
                fontWeight = FontWeight.SemiBold,
                color = SecondaryText,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 2.dp,
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(vertical = 4.dp)) { content() }
        }
    }
}

/**
 * The filled, circular send button. It springs to life only when there is
 * something to send — the accent and a subtle scale-in read as "ready". Shared
 * by the chat composer and the new-message composer so both send in exactly one gesture.
 */
@Composable
fun SendButton(enabled: Boolean, size: Int = 48, onSend: () -> Unit) {
    val scale by animateFloatAsState(if (enabled) 1f else 0.82f, label = "sendScale")
    val background = if (enabled) Accent else MaterialTheme.colorScheme.surfaceVariant
    Box(
        Modifier.size(size.dp).scale(scale).clip(CircleShape).background(background)
            .clickable(enabled = enabled) { onSend() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.AutoMirrored.Filled.Send, "Send",
            tint = if (enabled) OnAccent else SecondaryText,
            modifier = Modifier.size((size * 0.48f).dp)
        )
    }
}
