package com.veil.messages.sms

import com.veil.messages.data.MsgStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What a status report code means. Worth pinning because the failure is silent and in the
 * wrong direction: read a permanent-failure report as a success and Echo tells someone their
 * message arrived when the network has just said it never will.
 *
 * Ranges are 3GPP TS 23.040 §9.2.3.15 for GSM, and the shifted CDMA encoding documented on
 * `SmsMessage.getStatus()`.
 */
class DeliveryReportTest {

    @Test
    fun `zero is the handset acknowledging the message`() {
        assertEquals(MsgStatus.DELIVERED, DeliveryReport.classify(0x00))
    }

    @Test
    fun `the whole completed range counts as delivered`() {
        for (status in 0x00..0x1F) {
            assertEquals("status 0x%02X".format(status), MsgStatus.DELIVERED, DeliveryReport.classify(status))
        }
    }

    @Test
    fun `a service centre still retrying leaves the message alone`() {
        // 0x20 is "congestion", 0x21 "SME busy" — the network has not given up, so neither do we.
        for (status in 0x20..0x3F) {
            assertNull("status 0x%02X".format(status), DeliveryReport.classify(status))
        }
    }

    @Test
    fun `permanent errors fail`() {
        // 0x40 upwards is a permanent error, or a temporary one with no attempts left.
        assertEquals(MsgStatus.FAILED, DeliveryReport.classify(0x40))
        assertEquals(MsgStatus.FAILED, DeliveryReport.classify(0x41))
        assertEquals(MsgStatus.FAILED, DeliveryReport.classify(0x60))
        assertEquals(MsgStatus.FAILED, DeliveryReport.classify(0xFF))
    }

    @Test
    fun `an unreadable report changes nothing`() {
        assertNull(DeliveryReport.classify(-1))
    }

    /**
     * CDMA shifts its value up into bits 31–16 precisely so it can't be read as a GSM one.
     * Getting the boundary wrong the other way is the dangerous case: a CDMA permanent error
     * has a low byte of zero, which as a GSM code would read as "delivered".
     */
    @Test
    fun `CDMA error classes are read from bits 25 and 24`() {
        fun cdma(errorClass: Int, statusCode: Int) = (errorClass shl 24) or (statusCode shl 16)

        assertEquals(MsgStatus.DELIVERED, DeliveryReport.classify(cdma(0, 0)))
        assertNull(DeliveryReport.classify(cdma(2, 4)))
        assertEquals(MsgStatus.FAILED, DeliveryReport.classify(cdma(3, 5)))
    }

    @Test
    fun `a CDMA permanent error is not mistaken for a GSM success`() {
        val permanent = (3 shl 24) or (0 shl 16)
        assertEquals(0, permanent and 0xFF)
        assertEquals(MsgStatus.FAILED, DeliveryReport.classify(permanent))
    }
}
