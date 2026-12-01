package app.nfcfocus.tagtool

import javax.smartcardio.Card
import javax.smartcardio.CardException
import javax.smartcardio.CardTerminal
import javax.smartcardio.CommandAPDU
import javax.smartcardio.TerminalFactory
import app.nfcfocus.core.ntag.NfcException

/** USB-NFC-Leser über PC/SC (Windows: eingebaut, Linux: pcscd + libpcsclite, macOS: eingebaut). */
object Pcsc {
    init {
        // Linux: Java findet libpcsclite oft nicht automatisch
        if (System.getProperty("os.name").lowercase().contains("linux") && System.getProperty("sun.security.smartcardio.library") == null) {
            listOf("/usr/lib/x86_64-linux-gnu/libpcsclite.so.1", "/usr/lib/aarch64-linux-gnu/libpcsclite.so.1",
                "/usr/lib/libpcsclite.so.1", "/usr/lib64/libpcsclite.so.1")
                .firstOrNull { java.io.File(it).exists() }
                ?.let { System.setProperty("sun.security.smartcardio.library", it) }
        }
    }

    fun terminals(): List<CardTerminal> = try {
        val f = TerminalFactory.getDefault()
        if (f.type == "None") throw NfcException("PC/SC-Bibliothek nicht gefunden")
        f.terminals().list()
    } catch (e: NfcException) {
        throw NfcException("${e.message}. ${hint()}")
    } catch (e: Exception) {
        throw NfcException("Kein PC/SC verfügbar (${e.cause?.message ?: e.message}). ${hint()}")
    }

    private val os = System.getProperty("os.name").lowercase()

    fun hint(): String = when {
        os.contains("win") -> "Windows: USB-Leser einstecken – der Dienst \"Smartcard\" startet dann automatisch."
        os.contains("mac") -> "macOS: USB-Leser einstecken."
        else -> "Linux: 'sudo apt install pcscd libpcsclite1 && sudo systemctl enable --now pcscd', Leser einstecken."
    }

    fun terminal(index: Int?): CardTerminal {
        val list = terminals()
        if (list.isEmpty()) throw NfcException("Kein NFC-Leser gefunden. ${hint()}")
        return if (index != null) list.getOrNull(index) ?: throw NfcException("Leser #$index existiert nicht")
        else list.first()
    }

    /** Wartet auf einen Tag und liefert eine Verbindung. */
    fun connect(t: CardTerminal, timeoutMs: Long = 0): Connection {
        if (!t.waitForCardPresent(timeoutMs)) throw NfcException("Kein Tag aufgelegt (Timeout)")
        val card = try { t.connect("*") } catch (e: CardException) { throw NfcException("Verbindung fehlgeschlagen: ${e.message}") }
        return Connection(card)
    }

    class Connection(private val card: Card) : Apdu, AutoCloseable {
        private val ch = card.basicChannel
        override fun transmit(cmd: ByteArray): ByteArray = try {
            ch.transmit(CommandAPDU(cmd)).bytes
        } catch (e: CardException) { throw NfcException("Übertragung fehlgeschlagen – Tag zu früh entfernt? (${e.message})") }
        override fun close() { runCatching { card.disconnect(false) } }
    }
}
