package app.nfcfocus.admin

import android.nfc.Tag
import android.nfc.tech.NfcA
import app.nfcfocus.core.ntag.NfcException
import app.nfcfocus.core.ntag.NtagIo
import java.io.Closeable
import java.io.IOException

/** NTAG21x über Androids NfcA (READ 0x30, WRITE 0xA2, rohe Befehle). */
class NfcANtagIo(private val tag: Tag) : NtagIo, Closeable {
    private val nfca: NfcA = NfcA.get(tag) ?: throw NfcException("Kein NFC-A-Tag (NTAG erwartet)")

    init {
        try { nfca.connect(); nfca.timeout = 1500 }
        catch (e: IOException) { throw NfcException("Verbindung zum Tag fehlgeschlagen – ruhig halten") }
    }

    override fun uid(): ByteArray = tag.id

    override fun read4(page: Int): ByteArray = try {
        val r = nfca.transceive(byteArrayOf(0x30, page.toByte()))
        if (r.size < 16) throw NfcException("Seite $page: ${r.size} statt 16 Byte")
        r.copyOf(16)
    } catch (e: IOException) { throw NfcException("Lesen fehlgeschlagen (Seite $page) – Tag ruhig halten") }

    override fun write(page: Int, data: ByteArray) {
        try { nfca.transceive(byteArrayOf(0xA2.toByte(), page.toByte()) + data) }
        catch (e: IOException) { throw NfcException("Schreiben fehlgeschlagen (Seite $page) – geschützt oder bewegt") }
    }

    override fun transceive(cmd: ByteArray): ByteArray? = try { nfca.transceive(cmd) } catch (e: IOException) { null }

    override fun close() { runCatching { nfca.close() } }
}
