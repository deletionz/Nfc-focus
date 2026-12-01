package app.nfcfocus.tagtool

import app.nfcfocus.core.Ndef
import app.nfcfocus.core.TagSigner
import app.nfcfocus.core.TagVerification
import app.nfcfocus.core.TagVerifier
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.core.toHex
import app.nfcfocus.core.ntag.NfcException
import app.nfcfocus.core.ntag.Ntag
import app.nfcfocus.core.ntag.NtagType
import app.nfcfocus.core.ntag.SimulatedNtag
import app.nfcfocus.core.ntag.TagWriter
import app.nfcfocus.core.ntag.Ledger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TagToolTest {
    @TempDir lateinit var dir: File
    private val log = mutableListOf<String>()

    private fun key(): File {
        out = { log += it }
        val f = File(dir, "k.privkey")
        assertEquals(0, run(arrayOf("keygen", f.path)))
        return f
    }

    @AfterEach fun reset() { connector = null; out = ::println }

    /** Tag hinter simuliertem ACR122U -> testet auch die APDU-Übersetzung. */
    private fun ntag(sim: SimulatedNtag) = Ntag(AcrNtagIo(SimulatedReader(sim)))

    private fun pub(k: File) = TagSigner(k.readText().trim().hexToBytes()).publicKey

    @Test fun `schreiben verifizieren und app-kompatible ndef`() {
        for (type in NtagType.entries) {
            val k = File(dir, "k-$type.privkey"); out = { log += it }; run(arrayOf("keygen", k.path))
            val sim = SimulatedNtag(type = type)
            val r = writeOne(ntag(sim), k, null, "app.nfcfocus", lock = false)
            assertEquals(1L, r.serial); assertEquals(type, r.type)
            // So wie die App: Speicher ab Seite 4 -> TLV -> NDEF -> Payload -> Signatur
            val mem = sim.mem.drop(4).flatMap { it.toList() }.toByteArray()
            val recs = Ndef.decode(Ndef.fromTlv(mem)!!)
            assertEquals("app.nfcfocus", String(recs[1].payload))
            assertEquals(TagVerification.Valid(1), TagVerifier(pub(k)).verify(sim.uid, Ndef.findFocusPayload(recs)))
        }
    }

    @Test fun `ledger vergibt fortlaufend und erkennt bekannte UID`() {
        val k = key()
        val a = SimulatedNtag(uid = "04000000000001".hexToBytes())
        val b = SimulatedNtag(uid = "04000000000002".hexToBytes())
        assertEquals(1L, writeOne(ntag(a), k, null, null, false).serial)
        assertEquals(2L, writeOne(ntag(b), k, null, null, false).serial)
        assertEquals(1L, writeOne(ntag(a), k, null, null, false).serial) // neu beschreiben behält Serial
        assertEquals(2, Ledger(File(k.path + ".tags.csv")).entries().size)
        assertThrows<IllegalArgumentException> { writeOne(ntag(SimulatedNtag(uid = "04000000000003".hexToBytes())), k, 1, null, false) }
    }

    @Test fun `schreibschutz blockiert fremde und erlaubt eigenen Key`() {
        val k = key()
        val sim = SimulatedNtag()
        assertTrue(writeOne(ntag(sim), k, null, null, lock = true).locked)
        sim.reconnect()
        // Fremder Schreibversuch ohne Passwort scheitert
        assertThrows<NfcException> { ntag(sim).write(4, byteArrayOf(0, 0, 0, 0)) }
        // Fremder Key: wird erkannt und sauber abgelehnt
        val other = File(dir, "o.privkey"); run(arrayOf("keygen", other.path))
        sim.reconnect()
        assertThrows<NfcException> { TagWriter(ntag(sim), other.readText().trim().hexToBytes()).write(9, null, false) }
        // Eigener Key kann neu schreiben, Inhalt bleibt gültig, Passwort nicht auslesbar
        sim.reconnect()
        assertEquals(1L, writeOne(ntag(sim), k, null, "app.nfcfocus.debug", false).serial)
        val info = TagWriter.verify(ntag(sim), pub(k))
        assertEquals(TagVerification.Valid(1), info.verification)
        assertEquals(4, info.protectedFrom)
        assertArrayEquals(ByteArray(8), ntag(sim).read4(NtagType.NTAG215.pwd).copyOf(8)) // PWD+PACK nicht auslesbar
    }

    @Test fun `kopierter Inhalt auf anderem Tag ist ungueltig`() {
        val k = key()
        val orig = SimulatedNtag(uid = "04000000000001".hexToBytes())
        writeOne(ntag(orig), k, null, null, false)
        val clone = SimulatedNtag(uid = "04000000000009".hexToBytes())
        for (p in 4 until 40) clone.write(p, orig.mem[p])
        assertTrue(TagWriter.verify(ntag(clone), pub(k)).verification is TagVerification.Invalid)
    }

    @Test fun `cli simulate und fehlerfaelle`() {
        val k = key()
        log.clear()
        assertEquals(0, run(arrayOf("write", k.path, "--simulate", "--lock")))
        assertTrue(log.last().contains("Serial #1") && log.last().contains("schreibgeschützt"), log.toString())
        assertEquals(0, run(arrayOf("info", "--simulate", "--pubkey", pub(k).toHex())))
        assertEquals(0, run(arrayOf("batch", k.path, "--count", "1", "--simulate")))
        assertEquals(1, run(arrayOf("keygen", k.path))) // überschreibt nie
        assertEquals(1, run(arrayOf("write", File(dir, "fehlt").path, "--simulate")))
        assertEquals(1, run(arrayOf("write")))
        assertEquals(1, run(arrayOf("quatsch")))
        val p = TagSigner(k.readText().trim().hexToBytes()).sign("04AA".hexToBytes(), 5).toHex()
        assertEquals(0, run(arrayOf("verify", pub(k).toHex(), "04AA", p)))
        assertEquals(2, run(arrayOf("verify", pub(k).toHex(), "04AB", p)))
    }

    @Test fun `tag zu frueh entfernt`() {
        val k = key()
        val sim = SimulatedNtag()
        val reader = SimulatedReader(sim)
        val flaky = Apdu { cmd -> if (cmd[1] == 0xD6.toByte() && cmd[3] > 8) { sim.present = false }; reader.transmit(cmd) }
        assertThrows<NfcException> { writeOne(Ntag(AcrNtagIo(flaky)), k, null, null, false) }
        assertTrue(Ledger(File(k.path + ".tags.csv")).entries().isEmpty()) // kein Ledger-Eintrag bei Fehler
    }

    @Test fun `fabrikneuer Tag gilt als leer, nicht defekt`() {
        out = { log += it }
        info(ntag(SimulatedNtag()), null)
        assertTrue(log.any { it.contains("NDEF:       leer") }, log.toString())
        assertTrue(log.none { it.contains("defekt") }, log.toString())
    }
}
