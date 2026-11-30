package app.nfcfocus.tagtool

import app.nfcfocus.core.TagSigner
import app.nfcfocus.core.TagVerifier
import app.nfcfocus.core.TagVerification
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.core.toHex
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

private const val USAGE = """tagtool – Signier-Werkzeug für NFC-Focus-Tags

  keygen  <keyfile>                     Neuen Ed25519-Private-Key erzeugen (0600)
  pubkey  <keyfile>                     Public Key (hex) für die App ausgeben
  sign    <keyfile> <uid-hex> <serial>  Payload (hex) für einen Tag erzeugen
  verify  <pubkey-hex> <uid-hex> <payload-hex>
"""

fun main(args: Array<String>) {
    try {
        when (args.getOrNull(0)) {
            "keygen" -> keygen(File(args[1]))
            "pubkey" -> println(TagSigner(readKey(File(args[1]))).publicKey.toHex())
            "sign" -> println(TagSigner(readKey(File(args[1]))).sign(args[2].hexToBytes(), args[3].toLong()).toHex())
            "verify" -> when (val r = TagVerifier(args[1].hexToBytes()).verify(args[2].hexToBytes(), args[3].hexToBytes())) {
                is TagVerification.Valid -> println("OK serial=${r.serial}")
                is TagVerification.Invalid -> { System.err.println("UNGÜLTIG: ${r.reason}"); exitProcess(2) }
            }
            else -> { print(USAGE); exitProcess(if (args.isEmpty()) 0 else 1) }
        }
    } catch (e: IndexOutOfBoundsException) {
        System.err.print(USAGE); exitProcess(1)
    } catch (e: IllegalArgumentException) {
        System.err.println("Fehler: ${e.message}"); exitProcess(1)
    }
}

private fun keygen(file: File) {
    require(!file.exists()) { "$file existiert bereits – wird nicht überschrieben" }
    file.absoluteFile.parentFile?.mkdirs()
    file.writeText(TagSigner.generatePrivateKey().toHex() + "\n")
    runCatching { Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------")) }
    println("Private Key: $file  (SICHERN! Nie committen.)")
    println("Public Key:  ${TagSigner(readKey(file)).publicKey.toHex()}")
}

private fun readKey(file: File): ByteArray = file.readText().trim().hexToBytes()
