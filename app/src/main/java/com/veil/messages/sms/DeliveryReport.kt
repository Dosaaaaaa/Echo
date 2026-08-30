package com.veil.messages.sms

import com.veil.messages.data.MsgStatus

/**
 * Reading a status report — the small message the network sends back once a text either
 * reaches the other handset or gives up trying.
 *
 * Kept apart from [SmsStatusReceiver] and free of Android classes so the classification can be
 * proven in a unit test. `SmsMessage` is a stub under JVM tests, but the status *code* it hands
 * back is just an integer, and getting its meaning wrong is how a delivered message ends up
 * showing red — or worse, how one that never arrived reads as "Delivered".
 */
object DeliveryReport {

    /**
     * What a status report code means, or null when it means "not yet" and the message should
     * be left where it is.
     *
     * Two encodings arrive here, and `SmsMessage.getStatus()` documents both:
     *
     * **GSM** (3GPP TS 23.040 §9.2.3.15) puts the TP-Status in the low byte:
     *
     * | Range | Meaning |
     * | --- | --- |
     * | `0x00`–`0x1F` | delivered — `0x00` is "received by the recipient's handset" |
     * | `0x20`–`0x3F` | temporary problem, the service centre is still trying |
     * | `0x40`–`0xFF` | permanent failure, or a temporary one it has stopped retrying |
     *
     * **CDMA** shifts its own value up into bits 31–16 so it cannot be mistaken for a GSM one,
     * with an error class in bits 25–24: 0 is no error, 2 is temporary, 3 is permanent. That
     * shift is what tells the two apart here — a GSM report never exceeds `0xFF`.
     */
    fun classify(status: Int): MsgStatus? = when {
        // Negative is what our own receiver passes when it could not read the report at all.
        status < 0 -> null
        status <= 0xFF -> when {
            status < 0x20 -> MsgStatus.DELIVERED
            status < 0x40 -> null
            else -> MsgStatus.FAILED
        }
        else -> when ((status shr 24) and 0x03) {
            0 -> MsgStatus.DELIVERED
            2 -> null
            else -> MsgStatus.FAILED
        }
    }
}
