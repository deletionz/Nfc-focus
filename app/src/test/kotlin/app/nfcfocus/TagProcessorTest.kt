package app.nfcfocus

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import app.nfcfocus.core.TagVerifier
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.nfc.PairingRequest
import app.nfcfocus.nfc.ScanResult
import app.nfcfocus.nfc.TagProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TagProcessorTest {
    @get:Rule val tmp = TemporaryFolder()
    private val uid = "04A1B2C3D4E5F6".hexToBytes()

    private fun processor(): Pair<TagProcessor, app.nfcfocus.data.StateRepository> {
        val repo = TestUtil.repo(tmp.newFolder())
        return TagProcessor(repo, TagVerifier(BuildConfig.TAG_PUBLIC_KEY.hexToBytes())) to repo
    }

    private fun message(uid: ByteArray, serial: Long = 7): NdefMessage =
        TagProcessor.buildMessage(TestUtil.devSigner.sign(uid, serial), "app.nfcfocus")

    @Test fun `debug build nutzt DEV key`() {
        assertArrayEquals(TestUtil.devSigner.publicKey, BuildConfig.TAG_PUBLIC_KEY.hexToBytes())
    }

    @Test fun `ndef roundtrip ueber Bytes`() {
        val msg = NdefMessage(message(uid).toByteArray())
        assertEquals(69, TagProcessor.extractPayload(msg.records)!!.size)
        assertEquals("app.nfcfocus", String(msg.records[1].payload))
        assertNull(TagProcessor.extractPayload(arrayOf(NdefRecord.createUri("https://example.com"))))
        assertNull(TagProcessor.extractPayload(null))
    }

    @Test fun `koppeln dann toggle`() {
        val (p, repo) = processor()
        assertTrue(p.handle(uid, message(uid)) is ScanResult.Rejected) // nicht gekoppelt
        p.startPairing(PairingRequest("default", "Schreibtisch"))
        val paired = p.handle(uid, message(uid, 42))
        assertTrue(paired.toString(), paired is ScanResult.Paired)
        assertNull(p.pairing.value)
        assertEquals(42L, repo.state.value.tags.single().serial)
        assertTrue(p.handle(uid, message(uid)) is ScanResult.Locked)
        assertTrue(p.handle(uid, message(uid)) is ScanResult.Unlocked)
    }

    @Test fun `fremde und kopierte Tags werden abgelehnt`() {
        val (p, repo) = processor()
        p.startPairing(PairingRequest("default", "x"))
        // Payload eines anderen Tags auf diesen kopiert
        val copied = p.handle(uid, message("04FFFFFFFFFFFF".hexToBytes()))
        assertTrue(copied is ScanResult.Rejected)
        // Ohne Signatur
        assertTrue(p.handle(uid, NdefMessage(NdefRecord.createUri("https://x"))) is ScanResult.Rejected)
        assertTrue(p.handle(uid, null) is ScanResult.Rejected)
        assertTrue(p.handle(ByteArray(0), message(uid)) is ScanResult.Rejected)
        assertTrue(repo.state.value.tags.isEmpty())
        // Pairing bleibt aktiv, bis ein gültiger Tag kommt
        assertTrue(p.pairing.value != null)
    }

    @Test fun `unsignierte Tags wenn erlaubt`() {
        val (p, repo) = processor()
        repo.dispatch(app.nfcfocus.core.Event.UpdateSettings(repo.state.value.settings.copy(requireSignedTags = false)))
        p.startPairing(PairingRequest("default", "billig"))
        assertTrue(p.handle(uid, null) is ScanResult.Paired)
        assertTrue(p.handle(uid, null) is ScanResult.Locked)
    }

    @Test fun `PC-Tool-Bytes werden von Android geparst und akzeptiert`() {
        val (p, _) = processor()
        // Exakt die Bytes, die tagtool in den Tag-Speicher schreibt
        val tlv = app.nfcfocus.core.Ndef.toTlv(
            app.nfcfocus.core.Ndef.focusTagMessage(TestUtil.devSigner.sign(uid, 99), "app.nfcfocus.debug"))
        val ndefBytes = app.nfcfocus.core.Ndef.fromTlv(tlv)!!
        val androidMsg = NdefMessage(ndefBytes) // Androids Parser
        assertEquals("app.nfcfocus.debug", String(androidMsg.records[1].payload))
        assertArrayEquals(ndefBytes, androidMsg.toByteArray())
        // Und umgekehrt: Android-kodierte Message -> unser Codec
        assertEquals(2, app.nfcfocus.core.Ndef.decode(message(uid).toByteArray()).size)
        p.startPairing(PairingRequest("default", "PC"))
        val r = p.handle(uid, androidMsg)
        assertTrue(r.toString(), r is ScanResult.Paired)
    }
}
