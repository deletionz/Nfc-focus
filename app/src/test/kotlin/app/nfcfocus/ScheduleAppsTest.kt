package app.nfcfocus

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.nfcfocus.core.Event
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Zeitplan mit eigener App-Auswahl über die echte UI anlegen. */
@RunWith(RobolectricTestRunner::class)
class ScheduleAppsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun install(pkg: String, label: String) {
        val spm = shadowOf(ApplicationProvider.getApplicationContext<android.content.Context>().packageManager)
        val ai = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label }
        spm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
        spm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = ai; nonLocalizedLabel = label }
            nonLocalizedLabel = label
        })
    }

    @Test fun `zeitplan mit eigener app-auswahl anlegen`() {
        install("com.instagram.android", "Instagram"); install("com.google.android.youtube", "YouTube")
        val focus = ApplicationProvider.getApplicationContext<FocusApp>()
        rule.runOnIdle {
            val st = focus.repo.state.value
            focus.repo.dispatch(Event.UpdateSettings(st.settings.copy(onboardingDone = true)))
            focus.repo.dispatch(Event.UpsertProfile(st.profiles.first().copy(blockedPackages = setOf("com.instagram.android"))))
        }
        rule.onNodeWithTag("tab_2").performClick()
        rule.onNodeWithText("Zeitplan hinzufügen").performClick()
        rule.onNodeWithTag("sch_custom").performClick() // übernimmt Sperrliste und öffnet Auswahl
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("YouTube")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("YouTube").performClick()   // hinzufügen
        rule.onNodeWithText("Instagram").performClick() // entfernen
        rule.onNodeWithTag("sch_pick_done").performClick()
        rule.onNodeWithText("1 App ausgewählt").assertIsDisplayed()
        rule.onNodeWithTag("sch_save").performClick()
        rule.runOnIdle {
            assertEquals(setOf("com.google.android.youtube"), focus.repo.state.value.profiles.first().schedules.single().packages)
        }
        rule.onNodeWithText("Apps: YouTube").assertIsDisplayed()
    }
}
