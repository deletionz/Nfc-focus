package app.nfcfocus

import android.app.Notification
import app.nfcfocus.block.SilenceDecider
import app.nfcfocus.core.Event
import app.nfcfocus.core.FeatureFlags
import app.nfcfocus.core.FocusEngine
import app.nfcfocus.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationSilencerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val clock = TestUtil.Clock()
    private lateinit var repo: app.nfcfocus.data.StateRepository
    private val IG = "com.instagram.android"
    private val OWN = "app.nfcfocus.debug"

    @Before fun setup() {
        repo = TestUtil.repo(tmp.newFolder(), clock)
        val p = repo.state.value.profiles.first()
        repo.dispatch(Event.UpsertProfile(p.copy(blockedPackages = setOf(IG, "com.spotify.music"))))
        repo.dispatch(Event.UpdateSettings(Settings(features = FeatureFlags(notificationSilence = true))))
        repo.dispatch(Event.PairTag("AA", 1, "t", p.id))
    }

    private fun ms(pkg: String, ongoing: Boolean = false, cat: String? = null) = SilenceDecider.snoozeMs(repo, OWN, pkg, ongoing, cat)

    @Test fun `nur gesperrte apps waehrend sperre`() {
        assertNull(ms(IG)) // entsperrt
        repo.dispatch(Event.TagScanned("AA"))
        assertEquals(FocusEngine.SILENCE_CHUNK_MS, ms(IG))
        assertNull(ms("com.whatsapp")) // nicht gesperrt
        repo.dispatch(Event.TagScanned("AA"))
        assertNull(ms(IG)) // wieder entsperrt
    }

    @Test fun `timer bis zum ende`() {
        repo.dispatch(Event.StartTimer("default", 45))
        assertEquals(45 * 60_000L, ms(IG))
        clock.advance(44 * 60_000L + 59_500)
        assertNull("unter 1 s nicht mehr zurückstellen", ms(IG))
    }

    @Test fun `ausnahmen`() {
        repo.dispatch(Event.TagScanned("AA"))
        assertNull(ms("com.spotify.music", ongoing = true)) // Musik läuft weiter
        assertNull(ms(IG, cat = Notification.CATEGORY_CALL)) // Anrufe nie
        assertNull(ms(IG, cat = Notification.CATEGORY_ALARM))
        assertNull(ms("app.nfcfocus.debug")) // eigene
        assertNull(ms("app.nfcfocus.admin.debug"))
    }

    @Test fun `feature aus`() {
        repo.dispatch(Event.UpdateSettings(repo.state.value.settings.copy(features = FeatureFlags())))
        repo.dispatch(Event.TagScanned("AA"))
        assertNull(ms(IG))
    }
}
