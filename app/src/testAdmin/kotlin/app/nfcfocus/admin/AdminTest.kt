package app.nfcfocus.admin

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.nfcfocus.BuildConfig
import app.nfcfocus.TestUtil
import app.nfcfocus.core.TagSigner
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.core.ntag.Ledger
import app.nfcfocus.core.ntag.SimulatedNtag
import app.nfcfocus.core.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Robolectric kennt keinen AndroidKeyStore -> Test-Wrapper (XOR), Logik bleibt identisch. */
private class FakeWrapper : KeyWrapper {
    override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    override fun unwrap(blob: ByteArray) = wrap(blob)
}

@RunWith(RobolectricTestRunner::class)
class AdminTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val devKey get() = File("../dev-keys/DEV-ONLY.privkey").readText()

    private fun vault() = KeyVault(ctx.getSharedPreferences("v-${System.nanoTime()}", 0), FakeWrapper())

    @Test fun `schluesseldatei parsen`() {
        assertEquals(32, KeyVault.parseKeyFile(devKey).size)
        assertEquals(32, KeyVault.parseKeyFile("  ${devKey.trim().chunked(8).joinToString(" ")}\r\n").size)
        for (bad in listOf("", "zz".repeat(32), "AB".repeat(31), "AB".repeat(33))) {
            assertTrue(runCatching { KeyVault.parseKeyFile(bad) }.isFailure)
        }
    }

    @Test fun `vault speichert nur verschluesselt`() {
        val prefs = ctx.getSharedPreferences("vault-raw", 0)
        val v = KeyVault(prefs, FakeWrapper())
        val key = KeyVault.parseKeyFile(devKey)
        v.store(key)
        assertArrayEquals(key, v.load())
        val raw = prefs.all.values.joinToString()
        assertFalse("Klartext im Speicher!", raw.contains(key.toHex(), ignoreCase = true))
        assertArrayEquals(TestUtil.devSigner.publicKey, v.publicKey())
        v.delete(); assertNull(v.load())
    }

    @Test fun `admin schreibt tag den die kunden-app akzeptiert`() {
        val v = vault().apply { store(KeyVault.parseKeyFile(devKey)) }
        val c = AdminController(v, Ledger(File(tmp.root, "l.csv")), BuildConfig.TAG_PUBLIC_KEY.hexToBytes())
        assertEquals(true, c.keyMatchesApp())
        val sim = SimulatedNtag()
        val w = c.handle(sim, AdminSettings(aar = "app.nfcfocus.debug", lock = true))
        assertTrue(w.text, w.ok)
        assertTrue(w.text.contains("#1") && w.text.contains("geschützt"))
        val check = c.handle(sim, AdminSettings(null, false, Mode.VERIFY))
        assertTrue(check.text, check.ok && check.text.contains("#1"))

        // Exakt diese Bytes liest später die Kunden-App über Androids NDEF-Parser
        val ndef = app.nfcfocus.core.Ndef.fromTlv(sim.mem.drop(4).flatMap { it.toList() }.toByteArray())!!
        val repo = TestUtil.repo(tmp.newFolder())
        val proc = app.nfcfocus.nfc.TagProcessor(repo, app.nfcfocus.core.TagVerifier(BuildConfig.TAG_PUBLIC_KEY.hexToBytes()))
        proc.startPairing(app.nfcfocus.nfc.PairingRequest("default", "Admin"))
        assertTrue(proc.handle(sim.uid, android.nfc.NdefMessage(ndef)) is app.nfcfocus.nfc.ScanResult.Paired)
    }

    @Test fun `falscher schluessel wird gemeldet, fremde tags abgelehnt`() {
        val v = vault().apply { store(TagSigner.generatePrivateKey()) }
        val c = AdminController(v, Ledger(File(tmp.root, "l2.csv")), BuildConfig.TAG_PUBLIC_KEY.hexToBytes())
        assertEquals(false, c.keyMatchesApp())
        val sim = SimulatedNtag()
        assertTrue(c.handle(sim, AdminSettings(null, false)).ok) // schreiben geht …
        assertFalse(c.handle(sim, AdminSettings(null, false, Mode.VERIFY)).ok) // … aber App würde ablehnen
    }

    @Test fun `ohne schluessel und bei abriss sauberer fehler`() {
        val c = AdminController(vault(), Ledger(File(tmp.root, "l3.csv")), BuildConfig.TAG_PUBLIC_KEY.hexToBytes())
        assertEquals(LogEntry(false, "Kein Schlüssel importiert"), c.handle(SimulatedNtag(), AdminSettings(null, false)))
        val v = vault().apply { store(KeyVault.parseKeyFile(devKey)) }
        val c2 = AdminController(v, Ledger(File(tmp.root, "l4.csv")), BuildConfig.TAG_PUBLIC_KEY.hexToBytes())
        val sim = SimulatedNtag().apply { present = false }
        assertFalse(c2.handle(sim, AdminSettings(null, false)).ok)
        assertTrue(c2.ledger.entries().isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
class AdminActivityTest {
    @get:Rule val rule = createAndroidComposeRule<AdminActivity>()

    @Test fun `startet ohne schluessel mit import-hinweis`() {
        rule.onNodeWithText("Tag-Writer").assertIsDisplayed()
        rule.onNodeWithTag("import").assertIsDisplayed()
        rule.onNodeWithText("Erst Schlüssel importieren").assertIsDisplayed()
    }
}
