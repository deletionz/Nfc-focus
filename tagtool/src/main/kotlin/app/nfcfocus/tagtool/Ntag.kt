package app.nfcfocus.tagtool

import app.nfcfocus.core.ntag.NfcException
import app.nfcfocus.core.ntag.NtagIo
import app.nfcfocus.core.ntag.SimulatedNtag
import app.nfcfocus.core.toHex

/** Eine APDU-Verbindung zum Leser (PC/SC oder Simulator). */
fun interface Apdu {
    fun transmit(cmd: ByteArray): ByteArray
}

/**
 * NTAG21x über ACR122U-kompatible Pseudo-APDUs.
 * - UID:   FF CA 00 00 00
 * - READ:  FF B0 00 pp 10   (4 Seiten = 16 Byte)
 * - WRITE: FF D6 00 pp 04 dddddddd
 * - Roh:   FF 00 00 00 Lc D4 42 <cmd>  (PN533 InCommunicateThru, für GET_VERSION/PWD_AUTH)
 */
class AcrNtagIo(private val io: Apdu) : NtagIo {
    override fun uid(): ByteArray = ok(io.transmit(hex("FFCA000000")), "UID lesen")

    override fun read4(page: Int): ByteArray {
        val r = ok(io.transmit(byteArrayOf(0xFF.toByte(), 0xB0.toByte(), 0, page.toByte(), 0x10)), "Seite $page lesen")
        if (r.size != 16) throw NfcException("Seite $page: ${r.size} statt 16 Byte")
        return r
    }

    override fun write(page: Int, data: ByteArray) {
        ok(io.transmit(byteArrayOf(0xFF.toByte(), 0xD6.toByte(), 0, page.toByte(), 4) + data), "Seite $page schreiben")
    }

    override fun transceive(cmd: ByteArray): ByteArray? {
        val r = io.transmit(byteArrayOf(0xFF.toByte(), 0, 0, 0, (cmd.size + 2).toByte(), 0xD4.toByte(), 0x42) + cmd)
        // Erwartet: D5 43 00 <data> 90 00
        if (r.size < 5 || r[r.size - 2] != 0x90.toByte() || r[0] != 0xD5.toByte() || r[2] != 0.toByte()) return null
        return r.copyOfRange(3, r.size - 2)
    }

    private fun ok(r: ByteArray, what: String): ByteArray {
        if (r.size < 2 || r[r.size - 2] != 0x90.toByte() || r[r.size - 1] != 0.toByte()) {
            throw NfcException("$what fehlgeschlagen (SW=${r.takeLast(2).toByteArray().toHex()})")
        }
        return r.copyOf(r.size - 2)
    }

    companion object {
        fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

/** ACR122U-Leser mit simuliertem Tag – testet die APDU-Übersetzung mit. */
class SimulatedReader(val tag: SimulatedNtag = SimulatedNtag()) : Apdu {
    private val ok = byteArrayOf(0x90.toByte(), 0x00)
    private val fail = byteArrayOf(0x63, 0x00)

    override fun transmit(cmd: ByteArray): ByteArray {
        val c = cmd.map { it.toInt() and 0xFF }
        return try {
            when {
                c.take(5) == listOf(0xFF, 0xCA, 0, 0, 0) -> tag.uid() + ok
                c.take(3) == listOf(0xFF, 0xB0, 0) -> tag.read4(c[3]) + ok
                c.take(3) == listOf(0xFF, 0xD6, 0) -> { tag.write(c[3], cmd.copyOfRange(5, 9)); ok }
                c.size > 6 && c.take(4) == listOf(0xFF, 0, 0, 0) && c[5] == 0xD4 && c[6] == 0x42 -> {
                    val r = tag.transceive(cmd.copyOfRange(7, cmd.size))
                    if (r != null) byteArrayOf(0xD5.toByte(), 0x43, 0) + r + ok else byteArrayOf(0xD5.toByte(), 0x43, 0x01) + ok
                }
                else -> byteArrayOf(0x6A, 0x81.toByte())
            }
        } catch (e: NfcException) {
            if (!tag.present) throw e
            fail
        }
    }
}
