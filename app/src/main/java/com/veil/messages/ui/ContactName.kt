package com.veil.messages.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.veil.messages.data.ContactStore
import com.veil.messages.util.Contacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolves a phone number to a display name. The private encrypted address book is checked
 * first and reactively (so newly-saved contacts update the inbox instantly); otherwise it
 * falls back to a system lookup off the main thread, then to the raw number.
 */
@Composable
fun rememberDisplayName(number: String): String {
    val context = LocalContext.current
    val book by ContactStore.contacts.collectAsState()

    // Reactive private-book match — recomputes whenever the book changes.
    val local = remember(number, book) { ContactStore.nameFor(number) }
    if (local != null) return local

    return produceState(initialValue = number, number) {
        value = withContext(Dispatchers.IO) { Contacts.nameFor(context, number) }
    }.value
}
