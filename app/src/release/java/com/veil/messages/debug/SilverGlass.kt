package com.veil.messages.debug

import com.veil.messages.ui.theme.EchoColors

/** Release twin of the look being tried on in debug builds. There isn't one here. */
internal object SilverGlass {
    var on: Boolean
        get() = false
        set(_) {}

    fun colors(@Suppress("UNUSED_PARAMETER") dark: Boolean): EchoColors? = null
}
