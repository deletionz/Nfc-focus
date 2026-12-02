package app.nfcfocus

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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

    /** Animation bei ~0,7 s anhalten (Wellen sichtbar). */
    private fun animShot(name: String, c: app.nfcfocus.ui.Celebration) {
        rule.mainClock.autoAdvance = false
        rule.setContent { FocusTheme { app.nfcfocus.ui.ScanCelebration(c, onDone = {}) } }
        rule.mainClock.advanceTimeBy(700)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream()
            .use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun scan_gesperrt() = animShot("scan_gesperrt", app.nfcfocus.ui.Celebration.Locked)
    @Test fun scan_entsperrt() = animShot("scan_entsperrt", app.nfcfocus.ui.Celebration.Unlocked(83 * 60_000L))

    /** App-Icon: adaptives Icon (wie im Launcher) + Monochrom-Variante. */
    @Test fun appIcon() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val size = 512
        val out = Bitmap.createBitmap(size * 3 + 80, size + 40, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.rgb(230, 230, 235))
        val icon = ctx.getDrawable(R.mipmap.ic_launcher)!!
        icon.setBounds(20, 20, 20 + size, 20 + size); icon.draw(canvas)
        // Ohne Maske: voller Vordergrund auf Hintergrund (zeigt Safe Zone)
        val bg = ctx.getDrawable(R.drawable.ic_launcher_background)!!
        val fg = ctx.getDrawable(R.drawable.ic_launcher_foreground)!!
        for (d in listOf(bg, fg)) { d.setBounds(40 + size, 20, 40 + 2 * size, 20 + size); d.draw(canvas) }
        val mono = ctx.getDrawable(R.drawable.ic_launcher_monochrome)!!.mutate()
        mono.setTint(android.graphics.Color.rgb(40, 44, 90))
        mono.setBounds(60 + 2 * size, 20, 60 + 3 * size, 20 + size); mono.draw(canvas)
        File("build/screenshots").apply { mkdirs() }.resolve("app_icon.png").outputStream()
            .use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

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
        // Woche mit Fokus-Sitzungen füllen: Tag-Sperren an vergangenen Tagen
        val day = 24 * 3_600_000L
        val now = System.currentTimeMillis()
        var st = r.state.value
        listOf(6 to 50, 5 to 95, 4 to 30, 2 to 140, 1 to 75).forEach { (back, min) ->
            val start = now - back * day
            st = r.engine.reduce(st, app.nfcfocus.core.Event.TagScanned("04AA"), start).state
            st = r.engine.reduce(st, app.nfcfocus.core.Event.TagScanned("04AA"), start + min * 60_000L).state
        }
        r.replaceState(st)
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
    @Test fun start_woche() {
        prepare(locked = true)
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNode(androidx.compose.ui.test.hasTestTag("home"))
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("week_chart"))
            rule.waitForIdle()
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            File("build/screenshots").apply { mkdirs() }.resolve("start_woche.png").outputStream()
                .use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun capture(name: String) {
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream()
            .use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun timer_sheet() {
        prepare(locked = false)
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNode(androidx.compose.ui.test.hasTestTag("timer_more")).performClick()
            rule.onNode(androidx.compose.ui.test.hasTestTag("dur_480")).performClick()
            capture("timer_sheet")
        }
    }

    @Test fun apps() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val spm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        listOf("com.instagram.android" to "Instagram", "com.zhiliaoapp.musically" to "TikTok", "com.google.android.youtube" to "YouTube",
            "com.whatsapp" to "WhatsApp", "com.spotify.music" to "Spotify", "com.google.android.apps.maps" to "Maps").forEach { (pkg, label) ->
            val ai = android.content.pm.ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label; flags = 0 }
            val pi = android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = ai }
            spm.installPackage(pi)
            val ri = android.content.pm.ResolveInfo().apply {
                activityInfo = android.content.pm.ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = ai; nonLocalizedLabel = label }
                nonLocalizedLabel = label
            }
            spm.addResolveInfoForIntent(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), ri)
        }
        prepare(locked = false)
        val r = androidx.test.core.app.ApplicationProvider.getApplicationContext<FocusApp>().repo
        r.dispatch(app.nfcfocus.core.Event.UpdateSettings(r.state.value.settings.copy(
            features = r.state.value.settings.features.copy(notificationSilence = true))))
        r.dispatch(app.nfcfocus.core.Event.UpsertProfile(r.state.value.profiles.first().let {
            it.copy(blockedPackages = it.blockedPackages + "com.whatsapp", notificationsAllowed = setOf("com.whatsapp")) }))
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNode(androidx.compose.ui.test.hasTestTag("tab_1")).performClick()
            // Liste lädt im Hintergrund (IO) – warten, bis Einträge da sind
            rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Instagram")).fetchSemanticsNodes().isNotEmpty() }
            capture("apps")
            rule.onNode(androidx.compose.ui.test.hasTestTag("opts_com.whatsapp")).performClick()
            rule.waitForIdle()
            val bmp = rule.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap()
            File("build/screenshots").resolve("apps_optionen.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun zeitplaene() {
        val r = androidx.test.core.app.ApplicationProvider.getApplicationContext<FocusApp>().repo
        prepare(locked = false)
        r.dispatch(app.nfcfocus.core.Event.UpsertProfile(r.state.value.profiles.first().copy(schedules = listOf(
            app.nfcfocus.core.Schedule("w", (1..5).toSet(), 9 * 60, 17 * 60),
            app.nfcfocus.core.Schedule("n", (1..7).toSet(), 22 * 60, 7 * 60,
                packages = setOf("com.google.android.youtube", "com.supercell.clashroyale", "com.zhiliaoapp.musically", "com.netflix.mediaclient")),
        ))))
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNode(androidx.compose.ui.test.hasTestTag("tab_2")).performClick()
            capture("zeitplaene")
        }
    }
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
