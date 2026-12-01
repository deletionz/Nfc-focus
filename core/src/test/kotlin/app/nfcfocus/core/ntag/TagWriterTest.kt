package app.nfcfocus.core.ntag

import app.nfcfocus.core.Ndef
import app.nfcfocus.core.TagSigner
import app.nfcfocus.core.TagVerification
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Schreiblogik direkt auf Befehlsebene (ohne Leser) – gilt für PC-Tool und Admin-App gleichermaßen. */
class TagWriterTest {
    private val key = TagSigner.generatePrivateKey()
    private val pub = TagSigner(key).publicKey

    @Test fun `alle typen schreiben und verifizieren`() {
        for (t in NtagType.entries) {
            val sim = SimulatedNtag(type = t)
            val r = TagWriter(Ntag(sim), key).write(5, "app.nfcfocus", lock = false)
            assertEquals(t, r.type)
            assertEquals(TagVerification.Valid(5), TagWriter.verify(Ntag(sim), pub).verification)
            val recs = Ndef.decode(Ndef.fromTlv(sim.mem.drop(4).flatMap { it.toList() }.toByteArray())!!)
            assertEquals("app.nfcfocus", String(recs[1].payload))
        }
    }

    @Test fun `lock und rewrite mit eigenem key`() {
        val sim = SimulatedNtag()
        assertTrue(TagWriter(Ntag(sim), key).write(1, null, lock = true).locked)
        sim.reconnect()
        assertThrows<NfcException> { sim.write(4, ByteArray(4)) }
        assertThrows<NfcException> { TagWriter(Ntag(sim), TagSigner.generatePrivateKey()).write(2, null, false) }
        sim.reconnect()
        assertEquals(3L, TagWriter(Ntag(sim), key).write(3, null, false).serial)
        assertEquals(4, TagWriter.verify(Ntag(sim), pub).protectedFrom)
    }

    @Test fun `type erkennung ohne GET_VERSION ueber CC`() {
        val sim = SimulatedNtag(type = NtagType.NTAG213)
        val noVersion = object : NtagIo by sim { override fun transceive(cmd: ByteArray): ByteArray? = if (cmd[0] == 0x60.toByte()) null else sim.transceive(cmd) }
        assertEquals(NtagType.NTAG213, Ntag(noVersion).type())
    }
}
