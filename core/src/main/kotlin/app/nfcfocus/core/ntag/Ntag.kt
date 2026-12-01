package app.nfcfocus.core.ntag

import app.nfcfocus.core.toHex

class NfcException(msg: String) : Exception(msg)

/**
 * Minimale Verbindung zu einem NTAG21x. Implementiert vom PC-Tool (USB-Leser) und der Admin-App (Android NfcA).
 * Fehler beim Lesen/Schreiben -> [NfcException].
 */
interface NtagIo {
    fun uid(): ByteArray
    /** READ (0x30): 16 Byte ab [page] (4 Seiten, mit Wrap-around). */
    fun read4(page: Int): ByteArray
    /** WRITE (0xA2): genau 4 Byte. */
    fun write(page: Int, data: ByteArray)
    /** Roher NTAG-Befehl (GET_VERSION, PWD_AUTH). null bei NAK/Fehler. */
    fun transceive(cmd: ByteArray): ByteArray?
}

enum class NtagType(val ccSize: Int, val userBytes: Int, val cfg0: Int) {
    NTAG213(0x12, 144, 0x29),
    NTAG215(0x3E, 504, 0x83),
    NTAG216(0x6D, 872, 0xE3);

    val cfg1 get() = cfg0 + 1
    val pwd get() = cfg0 + 2
    val pack get() = cfg0 + 3
    val pages get() = pack + 1

    companion object {
        fun fromCc(cc: ByteArray): NtagType? = if (cc[0] != 0xE1.toByte()) null
        else entries.firstOrNull { it.ccSize == (cc[2].toInt() and 0xFF) }

        /** GET_VERSION-Antwort (8 Byte): Byte 6 = Speichergröße */
        fun fromVersion(v: ByteArray): NtagType? = if (v.size < 8 || v[2] != 0x04.toByte()) null
        else when (v[6].toInt() and 0xFF) { 0x0F -> NTAG213; 0x11 -> NTAG215; 0x13 -> NTAG216; else -> null }
    }
}

/** Komfortfunktionen über [NtagIo]. */
class Ntag(val io: NtagIo) {
    fun uid() = io.uid()
    fun read4(page: Int) = io.read4(page)
    fun write(page: Int, data: ByteArray) { require(data.size == 4); io.write(page, data) }

    fun readRange(fromPage: Int, bytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var p = fromPage
        while (out.size() < bytes) { out.write(io.read4(p)); p += 4 }
        return out.toByteArray().copyOf(bytes)
    }

    fun version(): ByteArray? = io.transceive(byteArrayOf(0x60))

    fun pwdAuth(pwd: ByteArray, expectedPack: ByteArray): Boolean {
        val pack = io.transceive(byteArrayOf(0x1B) + pwd) ?: return false
        return pack.size >= 2 && pack.copyOf(2).contentEquals(expectedPack)
    }

    fun type(): NtagType {
        version()?.let { v -> NtagType.fromVersion(v)?.let { return it } }
        val cc = io.read4(3)
        return NtagType.fromCc(cc) ?: throw NfcException("Kein NTAG213/215/216 (CC=${cc.copyOf(4).toHex()})")
    }
}
