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
        val dm = ctx.resources.displayMetrics
        val f = overlay.contentFrame()
        val lp = overlay.layoutParams()
        assertTrue("Rahmen muss innerhalb des Displays liegen: $f", f.y >= 0 && f.y + f.height <= dm.heightPixels)
        assertTrue("Breite: $f", f.width in 1..dm.widthPixels)
        assertEquals(f.height, lp.height); assertEquals(f.y, lp.y); assertEquals(f.width, lp.width)
        assertEquals(0, lp.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        // Touches außerhalb (Navigationsleiste) müssen durchgehen, Tasten (Zurück) bleiben beim Overlay
        assertTrue(lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL != 0)
        assertEquals(0, lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }

    @Test fun `rahmen spart echte leisten aus`() {
        // S24 hochkant: Statusleiste 80 px, 3-Tasten-Navigation 130 px
        assertEquals(BlockOverlay.Frame(0, 80, 1080, 2340 - 80 - 130), BlockOverlay.frameFrom(1080, 2340, 0, 80, 0, 130))
        // Querformat: Navigationsleiste rechts
        assertEquals(BlockOverlay.Frame(0, 60, 2340 - 130, 1080 - 60), BlockOverlay.frameFrom(2340, 1080, 0, 60, 130, 0))
        // Gestensteuerung: schmale Leiste
        assertEquals(BlockOverlay.Frame(0, 80, 1080, 2340 - 80 - 48), BlockOverlay.frameFrom(1080, 2340, 0, 80, 0, 48))
        // Unplausibel -> Fallback
        assertEquals(null, BlockOverlay.frameFrom(0, 0, 0, 0, 0, 0))
        assertEquals(null, BlockOverlay.frameFrom(100, 100, 0, 80, 0, 80))
    }

    @Test fun `hinweistext passend zur situation`() {
        val timer = app.nfcfocus.core.Decision.Block("d", app.nfcfocus.core.LockReason.TIMER, 0)
        assertTrue(app.nfcfocus.block.unlockHint(timer, hasTag = false).startsWith("Endet automatisch"))
        assertTrue(app.nfcfocus.block.unlockHint(timer, hasTag = true).contains("Tag"))
        val tag = app.nfcfocus.core.Decision.Block("d", app.nfcfocus.core.LockReason.TAG, null)
        assertTrue(app.nfcfocus.block.unlockHint(tag, hasTag = false).contains("Koppel"))
    }

    @Test fun `hintergrund nur mit overlay-erlaubnis und wird mit entfernt`() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
        overlay.show(IG, repo.decide(IG)); idle()
        assertEquals(null, overlay.backdropView)
        overlay.hide(); idle()

        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        overlay.show(IG, repo.decide(IG)); idle()
        val bd = overlay.backdropView!!
        assertTrue(bd.isAttachedToWindow)
        val lp = bd.layoutParams as WindowManager.LayoutParams
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, lp.type)
        assertTrue("Hintergrund darf keine Touches abfangen", lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, lp.height)
        repo.dispatch(Event.TagScanned("AA")); idle() // entsperren -> beides weg
        assertFalse(overlay.isShowing)
        assertFalse(bd.isAttachedToWindow)
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
    }
}

