package app.nfcfocus.core

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class NdefTest {
    private val payload = ByteArray(69) { it.toByte() }

    @Test fun `roundtrip focus tag`() {
        val msg = Ndef.focusTagMessage(payload, "app.nfcfocus")
        val recs = Ndef.decode(msg)
        assertEquals(2, recs.size)
        assertArrayEquals(payload, Ndef.findFocusPayload(recs))
        assertEquals("app.nfcfocus", String(recs[1].payload))
        // Header: MB|SR|TNF=4 = 0x94, letzter: ME|SR|TNF=4 = 0x54
        assertEquals(0x94, msg[0].toInt() and 0xFF)
    }

    @Test fun `passt auf NTAG213`() {
        val tlv = Ndef.toTlv(Ndef.focusTagMessage(payload, "app.nfcfocus.debug"))
        assert(tlv.size <= 144) { "zu groß: ${tlv.size}" }
    }

    @Test fun `long record und id`() {
        val big = NdefRec(NdefRec.TNF_WELL_KNOWN, "T".toByteArray(), ByteArray(300) { 7 }, id = byteArrayOf(1, 2))
        assertEquals(listOf(big), Ndef.decode(Ndef.encode(listOf(big))))
    }

    @Test fun `tlv mit null-tlv, lock-tlv und langen Längen`() {
        val msg = Ndef.focusTagMessage(payload, null)
        val mem = byteArrayOf(0x00, 0x01, 0x03, 0xA0.toByte(), 0x0C, 0x34) + Ndef.toTlv(msg) + ByteArray(20)
        assertArrayEquals(msg, Ndef.fromTlv(mem))
        val long = ByteArray(300) { 1 }
        assertArrayEquals(long, Ndef.fromTlv(Ndef.toTlv(long)))
        assertNull(Ndef.fromTlv(byteArrayOf(0xFE.toByte())))
        assertNull(Ndef.fromTlv(ByteArray(10)))
        assertNull(Ndef.fromTlv(byteArrayOf(0x03, 0x50, 1, 2))) // abgeschnitten
    }

    @Test fun `kaputte ndef wirft sauber`() {
        assertThrows<IllegalArgumentException> { Ndef.decode(byteArrayOf(0x94.toByte(), 16)) }
        assertThrows<IllegalArgumentException> { Ndef.decode(ByteArray(0)) }
    }
}
