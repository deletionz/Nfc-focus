package app.nfcfocus

import app.nfcfocus.block.BlockPolicy
import app.nfcfocus.core.Decision
import app.nfcfocus.core.Event
import app.nfcfocus.core.FeatureFlags
import app.nfcfocus.core.LockReason
import app.nfcfocus.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BlockPolicyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val clock = TestUtil.Clock()
    private lateinit var repo: app.nfcfocus.data.StateRepository
    private lateinit var policy: BlockPolicy
    private val blocked = mutableListOf<Pair<String, Decision>>()
    private val IG = "com.instagram.android"
    private val TT = "com.zhiliaoapp.musically"

    @Before fun setup() {
        repo = TestUtil.repo(tmp.newFolder(), clock)
        val p = repo.state.value.profiles.first()
        repo.dispatch(Event.UpsertProfile(p.copy(blockedPackages = setOf(IG), dailyLimitsMinutes = mapOf(TT to 2))))
        repo.dispatch(Event.UpdateSettings(Settings(features = FeatureFlags(dailyLimits = true))))
        repo.dispatch(Event.PairTag("AA", 1, "t", p.id))
        policy = BlockPolicy(repo, "app.nfcfocus.debug") { pkg, d -> blocked += pkg to d }
    }

    @Test fun `entsperrt nichts blockiert`() {
        policy.onForeground(IG)
        assertTrue(blocked.isEmpty())
    }

    @Test fun `gesperrte App wird blockiert und gezaehlt`() {
        repo.dispatch(Event.TagScanned("AA"))
        policy.onForeground(IG)
        assertEquals(IG, blocked.single().first)
        assertEquals(LockReason.TAG, (blocked.single().second as Decision.Block).reason)
        assertEquals(1, repo.state.value.stats.blockedAttempts.values.sum())
        // Eigene App und Systemoverlays nie blockieren
        policy.onForeground("app.nfcfocus.debug")
        policy.onForeground("com.android.systemui")
        assertEquals(1, blocked.size)
    }

    @Test fun `zeitplan startet waehrend App offen ist`() {
        repo.dispatch(Event.StartTimer(repo.state.value.profiles.first().id, 1))
        clock.advance(61_000)
        policy.onForeground(IG) // Timer abgelaufen -> frei
        assertTrue(blocked.isEmpty())
        repo.dispatch(Event.TagScanned("AA"))
        policy.recheck() // periodische Prüfung erwischt laufende App
        assertEquals(IG, blocked.single().first)
    }

    @Test fun `tageslimit wird ueber Vordergrundzeit erreicht`() {
        policy.onForeground(TT)
        clock.advance(50_000); policy.recheck()
        clock.advance(50_000); policy.recheck()
        assertTrue(blocked.isEmpty())
        // Tastatur-Overlay unterbricht die Zählung nicht
        policy.onForeground("com.samsung.android.honeyboard")
        clock.advance(30_000); policy.recheck()
        assertEquals(TT, blocked.single().first)
        assertEquals(LockReason.DAILY_LIMIT, (blocked.single().second as Decision.Block).reason)
    }

    @Test fun `bildschirm aus zaehlt nicht als Nutzung`() {
        policy.onForeground(TT)
        clock.advance(30_000)
        policy.onScreenOff()
        clock.advance(10 * 60_000)
        policy.onForeground(TT)
        assertEquals(30_000L, repo.state.value.usage.millis[TT])
    }

    @Test fun `grosse Luecken werden gedeckelt`() {
        policy.onForeground(TT)
        clock.advance(30 * 60_000)
        policy.onForeground("com.other")
        assertEquals(BlockPolicy.MAX_DELTA_MS, repo.state.value.usage.millis[TT])
    }

    @Test fun `heartbeat erkennt Force-Stop aber nicht Neustart`() {
        val prefs = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("hb-test", 0)
        val hb = app.nfcfocus.block.Heartbeat(prefs)
        assertEquals(false, hb.wasInterrupted(10_000_000, 1_000_000)) // nie gelaufen
        hb.beat(10_000_000)
        assertEquals(false, hb.wasInterrupted(10_060_000, 5_000_000))  // 1 min: normal
        assertEquals(true, hb.wasInterrupted(10_600_000, 5_000_000))   // 10 min weg, Gerät lief -> Umgehung
        assertEquals(false, hb.wasInterrupted(10_600_000, 300_000))    // 10 min weg, aber Neustart vor 5 min
    }

    @Test fun `achtsamkeits-pause nur beim oeffnen, nie mitten in der app`() {
        val YT = "com.google.android.youtube"
        val p = repo.state.value.profiles.first()
        repo.dispatch(Event.UpdateSettings(repo.state.value.settings.copy(
            features = repo.state.value.settings.features.copy(mindfulPause = true))))
        repo.dispatch(Event.UpsertProfile(repo.state.value.profiles.first().copy(mindfulPausePackages = setOf(YT))))

        policy.onForeground(YT)
        assertEquals("Pause beim Öffnen", 1, blocked.size)
        repo.dispatch(Event.PausePassed(YT)) // "Trotzdem öffnen"
        policy.onForeground("app.nfcfocus.debug") // Overlay-Fenster
        policy.onForeground(YT)
        assertEquals("nach Bestätigen keine zweite Pause", 1, blocked.size)

        // 10 Minuten in der App bleiben (Freigabe 5 min abgelaufen): Rechecks + In-App-Fenster
        repeat(40) { clock.advance(15_000); policy.recheck() }
        policy.onForeground(YT); policy.onForeground("com.samsung.android.honeyboard"); policy.onForeground(YT)
        assertEquals("keine Pause mitten in der Nutzung", 1, blocked.size)

        // App verlassen und später wieder öffnen -> Pause
        policy.onForeground("com.sec.android.app.launcher")
        policy.onForeground(YT)
        assertEquals("erneutes Öffnen nach Ablauf -> Pause", 2, blocked.size)
        assertTrue(blocked.last().second is app.nfcfocus.core.Decision.Pause)
    }

    @Test fun `sperre greift weiterhin mitten in der app`() {
        policy.onForeground(IG)
        assertTrue(blocked.isEmpty())
        repo.dispatch(Event.StartTimer(repo.state.value.profiles.first().id, 30)) // Zeitplan/Timer beginnt
        policy.recheck()
        assertEquals(IG, blocked.single().first)
    }
}
