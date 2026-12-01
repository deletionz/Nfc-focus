package app.nfcfocus.admin

import app.nfcfocus.core.TagVerification
import app.nfcfocus.core.ntag.Ledger
import app.nfcfocus.core.ntag.NfcException
import app.nfcfocus.core.ntag.Ntag
import app.nfcfocus.core.ntag.NtagIo
import app.nfcfocus.core.ntag.TagWriter
import app.nfcfocus.core.toHex
import java.io.File

enum class Mode { WRITE, VERIFY }

data class AdminSettings(val aar: String?, val lock: Boolean, val mode: Mode = Mode.WRITE)

data class LogEntry(val ok: Boolean, val text: String)

/** Logik des Tag-Writers – ohne Android-UI, damit testbar. */
class AdminController(
    private val vault: KeyVault,
    val ledger: Ledger,
    /** Public Key, den die Kunden-App dieses Builds erwartet. */
    private val appPublicKey: ByteArray,
) {
    fun keyMatchesApp(): Boolean? = vault.publicKey()?.contentEquals(appPublicKey)

    fun handle(io: NtagIo, s: AdminSettings): LogEntry = try {
        when (s.mode) {
            Mode.VERIFY -> verify(io)
            Mode.WRITE -> write(io, s)
        }
    } catch (e: NfcException) {
        LogEntry(false, e.message ?: "NFC-Fehler")
    } catch (e: IllegalArgumentException) {
        LogEntry(false, e.message ?: "Fehler")
    }

    private fun write(io: NtagIo, s: AdminSettings): LogEntry {
        val key = vault.load() ?: return LogEntry(false, "Kein Schlüssel importiert")
        val tag = Ntag(io)
        val uid = tag.uid().toHex()
        val serial = ledger.serialFor(uid) ?: ledger.nextSerial()
        val r = TagWriter(tag, key).write(serial, s.aar, s.lock)
        if (ledger.serialFor(uid) != serial) ledger.add(serial, uid, r.locked)
        return LogEntry(true, "#${r.serial}  ${r.type}  ${r.uid}  ${if (r.locked) "geschützt" else "ungeschützt"}  ✓ verifiziert")
    }

    private fun verify(io: NtagIo): LogEntry {
        val info = TagWriter.verify(Ntag(io), appPublicKey)
        val prot = if (info.protectedFrom != null) "geschützt" else "ungeschützt"
        return when (val v = info.verification) {
            is TagVerification.Valid -> LogEntry(true, "Original-Tag #${v.serial}  ${info.type}  $prot")
            is TagVerification.Invalid -> LogEntry(false, "Kein gültiger Tag für diese App: ${v.reason}")
            null -> LogEntry(false, "Kein Public Key")
        }
    }

    companion object {
        fun create(filesDir: File, vault: KeyVault, appPublicKey: ByteArray) =
            AdminController(vault, Ledger(File(filesDir, "tags.csv")), appPublicKey)
    }
}
