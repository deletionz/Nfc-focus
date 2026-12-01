package app.nfcfocus

import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import app.nfcfocus.block.BlockOverlay
import app.nfcfocus.core.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
class BlockOverlayTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val clock = TestUtil.Clock()
    private lateinit var repo: app.nfcfocus.data.StateRepository
    private lateinit var overlay: BlockOverlay
    private var homes = 0
    private val IG = "com.instagram.android"

    @Before fun setup() {
        repo = TestUtil.repo(tmp.newFolder(), clock)
        val p = repo.state.value.profiles.first()
        repo.dispatch(Event.UpsertProfile(p.copy(blockedPackages = setOf(IG))))
        repo.dispatch(Event.PairTag("AA", 1, "t", p.id))
        repo.dispatch(Event.TagScanned("AA"))
        // Robolectric: App-Overlay-Typ statt Accessibility-Overlay (gleiches Verhalten)
        overlay = BlockOverlay(ctx, repo, goHome = { homes++ }, windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun `zeigt overlay einmal und schliesst bei tag-entsperrung`() {
        overlay.show(IG, repo.decide(IG)); idle()
        assertTrue(overlay.isShowing)
        assertEquals(IG, overlay.shownFor)
        overlay.show(IG, repo.decide(IG)); idle() // kein zweites Fenster
        assertTrue(overlay.isShowing)
        repo.dispatch(Event.TagScanned("AA")); idle() // Entsperren per Tag (z.B. über TagActivity)
        assertFalse("Overlay muss nach Entsperren verschwinden", overlay.isShowing)
        assertEquals(0, homes) // App bleibt offen
    }

    @Test fun `timer-ende schliesst overlay`() {
        repo.dispatch(Event.TagScanned("AA")) // entsperren
        repo.dispatch(Event.StartTimer("default", 1))
        overlay.show(IG, repo.decide(IG)); idle()
        assertTrue(overlay.isShowing)
        clock.advance(61_000)
        repo.dispatch(Event.Tick); idle()
        assertFalse(overlay.isShowing)
    }

    @Test fun `zurueck-taste fuehrt zum startbildschirm`() {
        overlay.show(IG, repo.decide(IG)); idle()
        val v = overlay.currentView!!
        assertTrue(v.isAttachedToWindow)
        v.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK))
        v.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK))
        idle()
        assertEquals(1, homes)
        assertFalse(overlay.isShowing)
    }

    @Test fun `pause overlay und hide raeumt auf`() {
        overlay.show("com.youtube", app.nfcfocus.core.Decision.Pause(10)); idle()
        assertTrue(overlay.isShowing)
        val first = overlay.currentView!!
        overlay.show(IG, repo.decide(IG)); idle() // anderes Paket ersetzt
        assertEquals(IG, overlay.shownFor)
        assertFalse("altes Fenster nicht entfernt", first.isAttachedToWindow)
        val second = overlay.currentView!!
        overlay.destroy(); idle()
        assertFalse(overlay.isShowing)
        assertFalse("Fenster nicht entfernt", second.isAttachedToWindow)
    }

    @Test fun `overlay laesst status- und navigationsleiste frei`() {
        val lp = overlay.layoutParams()
        val bars = android.view.WindowInsets.Type.systemBars()
        assertEquals(bars, lp.fitInsetsTypes and bars)
        assertEquals(0, lp.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        assertEquals(0, lp.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
    }

    @Test fun `hinweistext passend zur situation`() {
        val timer = app.nfcfocus.core.Decision.Block("d", app.nfcfocus.core.LockReason.TIMER, 0)
        assertTrue(app.nfcfocus.block.unlockHint(timer, hasTag = false).startsWith("Endet automatisch"))
        assertTrue(app.nfcfocus.block.unlockHint(timer, hasTag = true).contains("Tag"))
        val tag = app.nfcfocus.core.Decision.Block("d", app.nfcfocus.core.LockReason.TAG, null)
        assertTrue(app.nfcfocus.block.unlockHint(tag, hasTag = false).contains("Koppel"))
    }
}
