package app.nfcfocus.tagtool

import app.nfcfocus.core.Ndef
import app.nfcfocus.core.TagSigner
import app.nfcfocus.core.TagVerification
import app.nfcfocus.core.TagVerifier
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.core.toHex
import app.nfcfocus.core.ntag.NfcException
import app.nfcfocus.core.ntag.Ntag
import app.nfcfocus.core.ntag.TagWriter
import app.nfcfocus.core.ntag.WriteResult
import app.nfcfocus.core.ntag.Ledger
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

private const val USAGE = """tagtool – NFC-Focus Tags signieren und beschreiben

Schlüssel:
  keygen  <keyfile>                       Neuen Private Key erzeugen (0600, nie überschreiben)
  pubkey  <keyfile>                       Public Key (hex) für den App-Build ausgeben

Mit USB-Leser (ACR122U o.ä., PC/SC):
  readers                                 Angeschlossene Leser auflisten
  info    [--pubkey HEX]                  Tag auslesen (+ Signatur prüfen)
  write   <keyfile> [--serial N] [--aar PKG|none] [--lock]
                                          Einen Tag beschreiben (Serial automatisch aus Ledger)
  batch   <keyfile> --count N [--aar PKG|none] [--lock]
                                          Mehrere Tags nacheinander (auflegen, warten, nächster)

Offline:
  sign    <keyfile> <uid-hex> <serial>    Payload (hex) erzeugen
  verify  <pubkey-hex> <uid-hex> <payload-hex>

Optionen:
  --reader N      Leser-Index (Standard: erster)
  --aar PKG       Android-App, die beim Scan öffnet (Standard app.nfcfocus; Debug: app.nfcfocus.debug)
  --lock          Schreibschutz per Passwort (aus deinem Key abgeleitet, nur du kannst neu schreiben)
  --simulate      Software-Tag statt Leser (zum Ausprobieren)

Ledger: <keyfile>.tags.csv protokolliert Serial ↔ UID.
"""

private class Args(raw: Array<String>) {
    val pos = mutableListOf<String>()
    val opts = mutableMapOf<String, String>()
    val flags = mutableSetOf<String>()
    init {
        var i = 0
        while (i < raw.size) {
            val a = raw[i]
            when {
                a in setOf("--lock", "--simulate", "--help", "-h") -> flags += a
                a.startsWith("--") -> { opts[a] = raw.getOrNull(i + 1) ?: throw IllegalArgumentException("$a braucht einen Wert"); i++ }
                else -> pos += a
            }
            i++
        }
    }
    fun p(i: Int, name: String) = pos.getOrNull(i) ?: throw IllegalArgumentException("<$name> fehlt")
}

/** Ausgabe-Senke (für Tests umleitbar). */
var out: (String) -> Unit = ::println
/** Tag-Quelle (für Tests/--simulate ersetzbar). */
var connector: ((Int?) -> Apdu)? = null

fun main(args: Array<String>) {
    // Umlaute auch in Windows-Konsolen / ohne LANG korrekt ausgeben
    System.setOut(java.io.PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8"))
    exitProcess(run(args))
}

fun run(raw: Array<String>): Int = try { runInner(raw) } catch (e: IllegalArgumentException) {
    out("Fehler: ${e.message}"); 1
} catch (e: NfcException) {
    out("NFC-Fehler: ${e.message}"); 3
}

private fun runInner(raw: Array<String>): Int {
    val a = Args(raw)
    if (a.flags.contains("--simulate")) { val sim = SimulatedReader(); connector = { sim } }
    val reader = a.opts["--reader"]?.toInt()
    when (a.pos.getOrNull(0)) {
        "keygen" -> keygen(File(a.p(1, "keyfile")))
        "pubkey" -> out(TagSigner(readKey(File(a.p(1, "keyfile")))).publicKey.toHex())
        "sign" -> out(TagSigner(readKey(File(a.p(1, "keyfile")))).sign(a.p(2, "uid").hexToBytes(), a.p(3, "serial").toLong()).toHex())
        "verify" -> return when (val r = TagVerifier(a.p(1, "pubkey").hexToBytes()).verify(a.p(2, "uid").hexToBytes(), a.p(3, "payload").hexToBytes())) {
            is TagVerification.Valid -> { out("OK serial=${r.serial}"); 0 }
            is TagVerification.Invalid -> { out("UNGÜLTIG: ${r.reason}"); 2 }
        }
        "readers" -> {
            val list = Pcsc.terminals()
            if (list.isEmpty()) { out("Kein NFC-Leser gefunden. USB-Leser eingesteckt? Linux: pcscd läuft?"); return 3 }
            list.forEachIndexed { i, t -> out("#$i  ${t.name}  ${if (t.isCardPresent) "(Tag aufgelegt)" else ""}") }
        }
        "info" -> withTag(reader) { info(it, a.opts["--pubkey"]?.hexToBytes()) }
        "write" -> {
            val keyFile = File(a.p(1, "keyfile"))
            withTag(reader) { writeOne(it, keyFile, a.opts["--serial"]?.toLong(), aar(a), a.flags.contains("--lock")) }
        }
        "batch" -> batch(File(a.p(1, "keyfile")), a.opts["--count"]?.toInt() ?: throw IllegalArgumentException("--count fehlt"),
            aar(a), a.flags.contains("--lock"), reader)
        null, "help" -> { out(USAGE); return if (raw.isEmpty() || raw[0] == "help") 0 else 1 }
        else -> { out(USAGE); return 1 }
    }
    return 0
}

private fun aar(a: Args): String? = when (val v = a.opts["--aar"]) { null -> "app.nfcfocus"; "none" -> null; else -> v }

private fun <T> withTag(reader: Int?, block: (Ntag) -> T): T {
    connector?.let { return block(Ntag(AcrNtagIo(it(reader)))) }
    val t = Pcsc.terminal(reader)
    out("Tag auf \"${t.name}\" legen …")
    return Pcsc.connect(t).use { block(Ntag(AcrNtagIo(it))) }
}

fun info(tag: Ntag, pubkey: ByteArray?) {
    val i = TagWriter.verify(tag, pubkey)
    out("UID:        ${i.uid}")
    out("Typ:        ${i.type ?: "unbekannt"}")
    out("Schutz:     ${i.protectedFrom?.let { "schreibgeschützt ab Seite $it" } ?: "keiner"}")
    val ndef = i.ndef
    if (ndef == null || ndef.isEmpty()) out("NDEF:       leer")
    else runCatching { Ndef.decode(ndef) }.onSuccess { recs ->
        recs.forEach { r -> out("NDEF:       tnf=${r.tnf} type=${String(r.type)} payload=${r.payload.size} B") }
    }.onFailure { out("NDEF:       defekt (${it.message})") }
    i.verification?.let { v ->
        out("Signatur:   " + when (v) { is TagVerification.Valid -> "GÜLTIG, Serial ${v.serial}"; is TagVerification.Invalid -> "UNGÜLTIG – ${v.reason}" })
    }
}

fun writeOne(tag: Ntag, keyFile: File, serialArg: Long?, aar: String?, lock: Boolean): WriteResult {
    val ledger = Ledger(File(keyFile.path + ".tags.csv"))
    val uid = tag.uid().toHex()
    val serial = serialArg ?: ledger.serialFor(uid) ?: ledger.nextSerial()
    val r = TagWriter(tag, readKey(keyFile)).write(serial, aar, lock)
    if (ledger.serialFor(uid) != serial) ledger.add(serial, uid, r.locked)
    out("[OK] ${r.type} ${r.uid}  Serial #${r.serial}  ${r.bytes} B  ${if (r.locked) "schreibgeschützt" else "ungeschützt"}  verifiziert")
    return r
}

private fun batch(keyFile: File, count: Int, aar: String?, lock: Boolean, reader: Int?) {
    readKey(keyFile) // früh scheitern
    val sim = connector
    var done = 0
    while (done < count) {
        out("[${done + 1}/$count] Nächsten Tag auflegen …")
        try {
            if (sim != null) writeOne(Ntag(AcrNtagIo(sim(reader))), keyFile, null, aar, lock)
            else {
                val t = Pcsc.terminal(reader)
                Pcsc.connect(t).use { writeOne(Ntag(AcrNtagIo(it)), keyFile, null, aar, lock) }
                out("   Tag entfernen …"); t.waitForCardAbsent(0)
            }
            done++
        } catch (e: NfcException) {
            out("   [FEHLER] ${e.message} – nochmal versuchen")
            if (sim != null) throw e
        }
    }
    out("Fertig: $done Tags beschrieben.")
}

private fun keygen(file: File) {
    require(!file.exists()) { "$file existiert bereits – wird nicht überschrieben" }
    file.absoluteFile.parentFile?.mkdirs()
    file.writeText(TagSigner.generatePrivateKey().toHex() + "\n")
    runCatching { Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------")) }
    out("Private Key: $file  (SICHERN! Nie committen, nie teilen.)")
    out("Public Key:  ${TagSigner(readKey(file)).publicKey.toHex()}")
}

private fun readKey(file: File): ByteArray {
    require(file.exists()) { "Schlüsseldatei $file nicht gefunden" }
    return file.readText().trim().hexToBytes().also { require(it.size == 32) { "Schlüsseldatei ungültig" } }
}
