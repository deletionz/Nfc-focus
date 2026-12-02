package app.nfcfocus

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.nfcfocus.core.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Benachrichtigungs-Stille pro App ein-/ausschalten. */
@RunWith(RobolectricTestRunner::class)
class AppOptionsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val WA = "com.whatsapp"

    private fun installFakeApp(pkg: String, label: String) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val spm = shadowOf(ctx.packageManager)
        val ai = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label }
        spm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
        spm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = ai; nonLocalizedLabel = label }
            nonLocalizedLabel = label
        })
    }

    @Test fun `stille pro app abschalten zeigt glocke und speichert`() {
        installFakeApp(WA, "WhatsApp")
        val focus = ApplicationProvider.getApplicationContext<FocusApp>()
        rule.runOnIdle {
            val st = focus.repo.state.value
            focus.repo.dispatch(Event.UpdateSettings(st.settings.copy(onboardingDone = true,
                features = st.settings.features.copy(notificationSilence = true))))
            focus.repo.dispatch(Event.UpsertProfile(st.profiles.first().copy(blockedPackages = setOf(WA))))
        }
        rule.onNodeWithTag("tab_1").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("WhatsApp")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("bell_$WA", useUnmergedTree = true).assertDoesNotExist() // Standard: zurückhalten
        rule.onNodeWithTag("opts_$WA").performClick()
        rule.onNodeWithText("Benachrichtigungen während der Sperre zurückhalten").assertIsDisplayed()
        rule.onNodeWithTag("silence_switch").performClick()
        rule.onNodeWithText("Kommen trotz Sperre sofort durch").assertIsDisplayed()
        rule.onNodeWithTag("options_save").performClick()
        rule.runOnIdle { assertEquals(setOf(WA), focus.repo.state.value.profiles.first().notificationsAllowed) }
        rule.onNodeWithTag("bell_$WA", useUnmergedTree = true).assertIsDisplayed()
        // Wieder einschalten -> Ausnahme weg
        rule.onNodeWithTag("opts_$WA").performClick()
        rule.onNodeWithTag("silence_switch").performClick()
        rule.onNodeWithTag("options_save").performClick()
        rule.runOnIdle { assertTrue(focus.repo.state.value.profiles.first().notificationsAllowed.isEmpty()) }
    }
}
