package app.nfcfocus.tagtool

import app.nfcfocus.core.toHex

/** Eine APDU-Verbindung zum Leser (PC/SC oder Simulator). */
fun interface Apdu {
    fun transmit(cmd: ByteArray): ByteArray
}

class NfcException(msg: String) : Exception(msg)

enum class NtagType(val ccSize: Int, val userBytes: Int, val cfg0: Int) {
    NTAG213(0x12, 144, 0x29),
    NTAG215(0x3E, 504, 0x83),
    NTAG216(0x6D, 872, 0xE3);

    val cfg1 get() = cfg0 + 1
    val pwd get() = cfg0 + 2
    val pack get() = cfg0 + 3

    companion object {
        fun fromCc(cc: ByteArray): NtagType? = if (cc[0] != 0xE1.toByte()) null
        else entries.firstOrNull { it.ccSize == (cc[2].toInt() and 0xFF) }

        /** GET_VERSION-Antwort: Byte 6 = Speichergröße */
        fun fromVersion(v: ByteArray): NtagType? = if (v.size < 8 || v[2] != 0x04.toByte()) null
        else when (v[6].toInt() and 0xFF) { 0x0F -> NTAG213; 0x11 -> NTAG215; 0x13 -> NTAG216; else -> null }
    }
}

/**
 * NTAG21x über ACR122U-kompatible Pseudo-APDUs.
 * - UID:   FF CA 00 00 00
 * - READ:  FF B0 00 pp 10   (4 Seiten = 16 Byte)
 * - WRITE: FF D6 00 pp 04 dddddddd
 * - Roh:   FF 00 00 00 Lc D4 42 <cmd>  (PN533 InCommunicateThru, für GET_VERSION/PWD_AUTH)
 */
class Ntag(private val io: Apdu) {
    fun uid(): ByteArray = ok(io.transmit(hex("FFCA000000")), "UID lesen")

    fun read4(page: Int): ByteArray {
        val r = ok(io.transmit(byteArrayOf(0xFF.toByte(), 0xB0.toByte(), 0, page.toByte(), 0x10)), "Seite $page lesen")
        if (r.size != 16) throw NfcException("Seite $page: ${r.size} statt 16 Byte")
        return r
    }

    fun readRange(fromPage: Int, bytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var p = fromPage
        while (out.size() < bytes) { out.write(read4(p)); p += 4 }
        return out.toByteArray().copyOf(bytes)
    }

    fun write(page: Int, data: ByteArray) {
        require(data.size == 4)
        ok(io.transmit(byteArrayOf(0xFF.toByte(), 0xD6.toByte(), 0, page.toByte(), 4) + data), "Seite $page schreiben")
    }

    fun raw(cmd: ByteArray): ByteArray? {
        val r = io.transmit(byteArrayOf(0xFF.toByte(), 0, 0, 0, (cmd.size + 2).toByte(), 0xD4.toByte(), 0x42) + cmd)
        // Erwartet: D5 43 00 <data> 90 00
        if (r.size < 5 || r[r.size - 2] != 0x90.toByte() || r[0] != 0xD5.toByte() || r[2] != 0.toByte()) return null
        return r.copyOfRange(3, r.size - 2)
    }

    fun version(): ByteArray? = raw(byteArrayOf(0x60))

    /** true bei korrektem Passwort und passendem PACK. */
    fun pwdAuth(pwd: ByteArray, expectedPack: ByteArray): Boolean {
        val pack = raw(byteArrayOf(0x1B) + pwd) ?: return false
        return pack.size >= 2 && pack.copyOf(2).contentEquals(expectedPack)
    }

    fun type(): NtagType {
        version()?.let { v -> NtagType.fromVersion(v)?.let { return it } }
        return NtagType.fromCc(read4(3)) ?: throw NfcException("Kein NTAG213/215/216 (CC=${read4(3).copyOf(4).toHex()})")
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
