package com.veil.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veil.messages.R
import com.veil.messages.ui.theme.Accent
import com.veil.messages.ui.theme.SecondaryText

enum class Tab { CHATS, CONTACTS }

/**
 * The pill that floats over the foot of the inbox and the address book.
 *
 * [onVault] is null when Vault is not on the phone, and its tab is then left out: Vault is an app
 * of its own, and a tab that can only apologise is worse than no tab.
 */
@Composable
fun TabBar(selected: Tab, onChats: () -> Unit, onContacts: () -> Unit, onVault: (() -> Unit)?) {
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 6.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.frosted(CircleShape).pointerInput(Unit) {}.padding(5.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            TabItem(Icons.Filled.ChatBubble, stringResource(R.string.tab_chats), selected == Tab.CHATS, onChats)
            TabItem(Icons.Filled.People, stringResource(R.string.tab_contacts), selected == Tab.CONTACTS, onContacts)
            if (onVault != null) TabItem(Icons.Filled.Lock, stringResource(R.string.tab_vault), false, onVault)
        }
    }
}

@Composable
private fun TabItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) Accent else SecondaryText
    Column(
        Modifier.clip(CircleShape)
            .background(if (selected) Accent.copy(alpha = 0.07f) else Color.Transparent)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .defaultMinSize(minWidth = 88.dp, minHeight = 50.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Text(
            label, fontSize = 12.sp, color = color, maxLines = 1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}
