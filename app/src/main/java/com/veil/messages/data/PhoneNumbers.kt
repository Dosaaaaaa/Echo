package com.veil.messages.data

/**
 * Shared phone-number comparison. Numbers reach us in every shape ("+1 (555) 123-4567",
 * "5551234567", "555-123-4567") and must still resolve to the same person, so everything
 * that matches an address — the address book, favourites, the notification actions —
 * compares digits only.
 */
object PhoneNumbers {

    /** Digits only, so "+1 (555) 123-4567" and "5551234567" compare equal. */
    fun digits(number: String): String = number.filter { it.isDigit() }

    /**
     * A stable identity for an address, used as a map/set key. Phone numbers collapse to
     * their last ten digits so a country code doesn't split one person in two; alphanumeric
     * senders (short codes, "VM-ALERTS") fall back to their lowercased text.
     */
    fun key(address: String): String {
        val d = digits(address)
        return if (d.length >= 7) d.takeLast(10) else address.trim().lowercase()
    }

    /**
     * Whether a text can be sent here at all. A bank or a shop writes under a name ("VM-ALERTS"),
     * and there is no number behind it to answer.
     */
    fun isNumber(address: String): Boolean = address.any { it.isDigit() } && address.none { it.isLetter() }

    /** Match on full equality or a shared 7+ digit suffix (handles country-code differences). */
    fun matches(a: String, b: String): Boolean {
        val x = digits(a)
        val y = digits(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val min = minOf(x.length, y.length)
        if (min < 7) return false
        return x.takeLast(min) == y.takeLast(min)
    }
}
