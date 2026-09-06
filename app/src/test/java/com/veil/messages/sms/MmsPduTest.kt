package com.veil.messages.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Reading the sender out of an `M-Notification.ind`. Echo cannot fetch a picture message yet,
 * but it holds the MMS role, so without this the message disappears with no trace — and a
 * notice that can name the person is worth a great deal more than one that cannot.
 *
 * The bytes below are assembled the way a carrier sends them (WAP-230-WSP §8.4.2), so a
 * change to the parser has to keep working against a real shape rather than a convenient one.
 */
class MmsPduTest {

    /** Builds an M-Notification.ind with the header fields in the order carriers send them. */
    private fun notification(from: ByteArray?): ByteArray {
        val out = ArrayList<Byte>()
        fun byte(v: Int) = out.add(v.toByte())
        fun text(s: String) { s.forEach { byte(it.code) }; byte(0) }

        byte(0x8C); byte(0x82)                 // X-Mms-Message-Type = m-notification-ind
        byte(0x98); text("NOK5CjA0MDA")        // X-Mms-Transaction-Id
        byte(0x8D); byte(0x90)                 // X-Mms-MMS-Version = 1.0
        from?.let { byte(0x89); it.forEach(out::add) }
        byte(0x96); text("Picture")            // Subject
        byte(0x8A); byte(0x80)                 // X-Mms-Message-Class = personal
        byte(0x8E); byte(0x02); byte(0x1D); byte(0x4C)   // X-Mms-Message-Size, long integer
        byte(0x88); byte(0x04); byte(0x81); byte(0x02); byte(0x01); byte(0x2C) // Expiry
        byte(0x83); text("http://mms.example/abc")       // X-Mms-Content-Location
        return out.toByteArray()
    }

    /** A From carrying the address as a plain text string. */
    private fun plainFrom(address: String): ByteArray {
        val bytes = address.toByteArray(Charsets.UTF_8)
        return byteArrayOf((bytes.size + 2).toByte(), 0x80.toByte()) + bytes + byteArrayOf(0)
    }

    /** A From whose address is prefixed with a length and a charset. */
    private fun charsetFrom(address: String, charset: Int = 0xEA): ByteArray {
        val bytes = address.toByteArray(Charsets.UTF_8)
        val inner = byteArrayOf((bytes.size + 2).toByte(), charset.toByte()) + bytes + byteArrayOf(0)
        return byteArrayOf((inner.size + 1).toByte(), 0x80.toByte()) + inner
    }

    @Test
    fun `reads a plain address and drops the MMS type suffix`() {
        val pdu = notification(plainFrom("+919900012345/TYPE=PLMN"))
        assertEquals("+919900012345", MmsPdu.senderOf(pdu))
    }

    @Test
    fun `reads an address behind a charset`() {
        val pdu = notification(charsetFrom("+919900012345/TYPE=PLMN"))
        assertEquals("+919900012345", MmsPdu.senderOf(pdu))
    }

    @Test
    fun `an address with no type suffix survives intact`() {
        assertEquals("9900012345", MmsPdu.senderOf(notification(plainFrom("9900012345"))))
    }

    @Test
    fun `an alphanumeric sender comes through as it is`() {
        assertEquals("VM-ALERTS", MmsPdu.senderOf(notification(plainFrom("VM-ALERTS/TYPE=PLMN"))))
    }

    @Test
    fun `insert-address-token means the header does not carry a number`() {
        // 0x81 is the sender asking the network to fill their own number in later. There is
        // genuinely nothing to read, and inventing one would be worse than saying nothing.
        val pdu = notification(byteArrayOf(0x01, 0x81.toByte()))
        assertNull(MmsPdu.senderOf(pdu))
    }

    @Test
    fun `a notification with no From at all is not a failure`() {
        assertNull(MmsPdu.senderOf(notification(null)))
    }

    @Test
    fun `nothing here throws on rubbish`() {
        // The caller posts its notice either way, so every one of these has to come back null
        // rather than take the receiver down with it.
        assertNull(MmsPdu.senderOf(ByteArray(0)))
        assertNull(MmsPdu.senderOf(byteArrayOf(0x00)))
        assertNull(MmsPdu.senderOf(byteArrayOf(0x89.toByte())))
        assertNull(MmsPdu.senderOf(byteArrayOf(0x89.toByte(), 0x7F)))
        assertNull(MmsPdu.senderOf(ByteArray(64) { 0x89.toByte() }))
        assertNull(MmsPdu.senderOf(ByteArray(200) { (it * 7).toByte() }))
    }

    @Test
    fun `a truncated From does not read past the end`() {
        val full = notification(plainFrom("+919900012345/TYPE=PLMN"))
        // Every prefix of a real notification must either parse or give up quietly.
        for (length in 0..full.size) {
            MmsPdu.senderOf(full.copyOf(length))
        }
    }
}
