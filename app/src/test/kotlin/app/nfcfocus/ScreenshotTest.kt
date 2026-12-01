package app.nfcfocus

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.nfcfocus.block.BlockContent
import app.nfcfocus.block.FocusStats
import app.nfcfocus.block.PauseContent
import app.nfcfocus.block.QUOTES
import app.nfcfocus.core.Decision
import app.nfcfocus.core.LockReason
import app.nfcfocus.ui.FocusTheme
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Rendert Bildschirme als PNG (Robolectric Native Graphics) – nur mit SCREENSHOTS=1:
 *   SCREENSHOTS=1 ./gradlew :app:testCustomerDebugUnitTest --tests '*ScreenshotTest*'
 * Ausgabe: app/build/screenshots/
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h914dp-xxhdpi") // ~Galaxy S24
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()

    @Before fun only() = assumeTrue(System.getenv("SCREENSHOTS") != null)

    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.setContent { FocusTheme(content) }
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun sperrbildschirm() = shot("sperrbildschirm") {
        BlockContent("Instagram", Decision.Block("d", LockReason.TIMER, System.currentTimeMillis() + 3_600_000),
            emergencyRemaining = 2, hasTag = true, stats = FocusStats(83 * 60_000L, 4, 7), quote = QUOTES[0],
            onHome = {}, onEmergency = { null })
    }

    @Test fun pause() = shot("pause") { PauseContent("YouTube", 10, {}, {}) }

}

/** Ganze Startseite über die echte MainActivity mit Testdaten. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h914dp-xxhdpi")
class HomeScreenshotTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createEmptyComposeRule()

    @Before fun only() = assumeTrue(System.getenv("SCREENSHOTS") != null)

    private fun prepare(locked: Boolean) {
        val r = androidx.test.core.app.ApplicationProvider.getApplicationContext<FocusApp>().repo
        val p = r.state.value.profiles.first()
        r.dispatch(app.nfcfocus.core.Event.UpdateSettings(r.state.value.settings.copy(onboardingDone = true)))
        r.dispatch(app.nfcfocus.core.Event.UpsertProfile(p.copy(blockedPackages = setOf("com.instagram.android", "com.zhiliaoapp.musically", "com.google.android.youtube"))))
        r.dispatch(app.nfcfocus.core.Event.PairTag("04AA", 17, "Schreibtisch", p.id))
        repeat(5) { r.dispatch(app.nfcfocus.core.Event.BlockedAttempt("com.instagram.android")) }
        if (locked) r.dispatch(app.nfcfocus.core.Event.StartTimer(p.id, 95))
    }

    private fun shot(name: String) {
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream()
                .use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun start_gesperrt() { prepare(locked = true); shot("start_gesperrt") }

    private fun tab(i: Int, name: String) {
        prepare(locked = false)
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNode(androidx.compose.ui.test.hasTestTag("tab_$i")).performClick()
            rule.waitForIdle()
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream()
                .use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    @Test fun zeitplaene() = tab(2, "zeitplaene")
    @Test fun einstellungen() = tab(3, "einstellungen")

    @Test fun einrichtung() {
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            File("build/screenshots").apply { mkdirs() }.resolve("einrichtung.png").outputStream()
                .use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    @Test fun start_frei() { prepare(locked = false); shot("start_frei") }
}
