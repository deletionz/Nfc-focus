package app.nfcfocus

import androidx.test.core.app.ApplicationProvider
import app.nfcfocus.block.GrayscaleController
import app.nfcfocus.block.SecureSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class FakeSettings(var writable: Boolean = true) : SecureSettings {
    val map = mutableMapOf<String, Int>()
    override fun getInt(key: String, def: Int) = map[key] ?: def
    override fun putInt(key: String, value: Int): Boolean { if (writable) map[key] = value; return writable }
}

@RunWith(RobolectricTestRunner::class)
class GrayscaleTest {
    private fun prefs(n: String) = ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences(n, 0)
    private val E = GrayscaleController.ENABLED
    private val M = GrayscaleController.MODE

    @Test fun `an und aus stellt urzustand wieder her`() {
        val s = FakeSettings().apply { map[M] = 11 } // Nutzer hatte Farbkorrektur-Modus 11, deaktiviert
        val g = GrayscaleController(s, prefs("g1"))
        g.apply(true)
        assertEquals(1, s.map[E]); assertEquals(0, s.map[M])
        g.apply(true) // idempotent
        g.apply(false)
        assertEquals(0, s.map[E]); assertEquals(11, s.map[M])
    }

    @Test fun `vom nutzer selbst aktivierte graustufen bleiben`() {
        val s = FakeSettings().apply { map[E] = 1; map[M] = 0 }
        val g = GrayscaleController(s, prefs("g2"))
        g.apply(true); g.apply(false)
        assertEquals("nicht unsere -> nicht ausschalten", 1, s.map[E])
    }

    @Test fun `ohne berechtigung kein absturz und kein falscher zustand`() {
        val s = FakeSettings(writable = false)
        val g = GrayscaleController(s, prefs("g3"))
        g.apply(true); g.apply(false)
        assertEquals(null, s.map[E])
    }

    @Test fun `ueberlebt neustart des dienstes`() {
        val s = FakeSettings()
        GrayscaleController(s, prefs("g4")).apply(true)
        GrayscaleController(s, prefs("g4")).apply(false) // neue Instanz, gleiche Prefs
        assertEquals(0, s.map[E])
    }
}
