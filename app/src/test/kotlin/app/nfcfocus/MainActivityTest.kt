package app.nfcfocus

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)

class MainActivityTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    /** Bestehende Tests prüfen die Haupt-App: Onboarding überspringen. */
    private fun skipOnboarding() { rule.onNodeWithTag("ob_skip").performClick(); rule.waitForIdle() }

    @Test fun `start zeigt Einrichtung und Koppeln`() {
        skipOnboarding()
        rule.onNodeWithTag("home").performScrollToNode(hasTestTag("setup"))
        rule.onNodeWithTag("setup").assertIsDisplayed()
        rule.onNodeWithText("Tag koppeln", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("home").performScrollToNode(hasTestTag("pair"))
        rule.onNodeWithTag("pair").performClick()
        rule.onNodeWithText("Weiter").performClick()
        rule.onNodeWithText("Halte jetzt den Tag ans Handy …").assertIsDisplayed()
    }

    @Test fun `alle Tabs rendern`() {
        skipOnboarding()
        rule.onNodeWithTag("tab_1").performClick()
        rule.onNodeWithText("Apps sperren").assertIsDisplayed()
        rule.onNodeWithTag("tab_2").performClick()
        rule.onNodeWithText("Zeitplan hinzufügen").performClick()
        rule.onNodeWithText("Speichern").performClick()
        rule.onNodeWithText("22:00 – 07:00").assertIsDisplayed()
        rule.onNodeWithTag("tab_3").performClick()
        rule.onNodeWithText("Funktionen").assertIsDisplayed()
    }

    @Test fun `warnung wenn gesperrt aber dienst aus`() {
        val focus = androidx.test.core.app.ApplicationProvider.getApplicationContext<FocusApp>()
        skipOnboarding()
        rule.onNodeWithTag("home").assertExists()
        assertNoWarning()
        rule.runOnIdle { focus.repo.dispatch(app.nfcfocus.core.Event.StartTimer("default", 30)) }
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag("service_warning").assertIsDisplayed()
        rule.onNodeWithText("Eine Sperre ist aktiv, aber Apps werden gerade NICHT blockiert.").assertIsDisplayed()
    }

    private fun assertNoWarning() = rule.onNodeWithTag("service_warning").assertDoesNotExist()

    @Test fun `onboarding fuehrt durch die schritte`() {
        rule.onNodeWithTag("onboarding").assertIsDisplayed()
        rule.onNodeWithText("Willkommen").assertIsDisplayed()
        rule.onNodeWithTag("ob_start").performClick()
        // Erster offener Schritt: Sperrdienst mit Offenlegung, Weiter gesperrt bis aktiviert
        rule.onNodeWithText("Sperrdienst aktivieren").assertIsDisplayed()
        rule.onNodeWithText("Was die App damit macht:", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("ob_next").assertIsNotEnabled()
        rule.onNodeWithText("Zurück").performClick()
        rule.onNodeWithText("Willkommen").assertIsDisplayed()
    }

    @Test fun `bestandsnutzer sehen kein onboarding`() {
        val focus = androidx.test.core.app.ApplicationProvider.getApplicationContext<FocusApp>()
        rule.runOnIdle {
            val p = focus.repo.state.value.profiles.first()
            focus.repo.dispatch(app.nfcfocus.core.Event.UpsertProfile(p.copy(blockedPackages = setOf("x"))))
            focus.repo.flush()
            focus.init(java.io.File(focus.filesDir, "state.json")) // wie App-Neustart
        }
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag("onboarding").assertDoesNotExist()
        rule.onNodeWithTag("home").assertExists()
    }

    @Test fun `erster offener schritt`() {
        assertEquals(app.nfcfocus.ui.OnboardingStep.ACCESSIBILITY, app.nfcfocus.ui.firstOpenStep(false, false, false, false))
        assertEquals(app.nfcfocus.ui.OnboardingStep.APPS, app.nfcfocus.ui.firstOpenStep(true, true, true, false))
        assertEquals(app.nfcfocus.ui.OnboardingStep.OVERLAY, app.nfcfocus.ui.firstOpenStep(true, true, true, false, overlay = false))
        assertEquals(app.nfcfocus.ui.OnboardingStep.TAG, app.nfcfocus.ui.firstOpenStep(true, true, true, true))
    }

    @Test fun `notfall zeitraum woche und monat umschalten`() {
        skipOnboarding()
        val focus = androidx.test.core.app.ApplicationProvider.getApplicationContext<FocusApp>()
        rule.onNodeWithTag("home").performScrollToNode(androidx.compose.ui.test.hasText("Notfall-Entsperrungen diese Woche", substring = true))
        rule.onNodeWithText("Notfall-Entsperrungen diese Woche", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("tab_3").performClick()
        rule.onNodeWithTag("period_MONTH").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(app.nfcfocus.core.EmergencyPeriod.MONTH, focus.repo.state.value.settings.emergencyPeriod) }
        rule.onNodeWithTag("tab_0").performClick()
        rule.onNodeWithTag("home").performScrollToNode(androidx.compose.ui.test.hasText("Notfall-Entsperrungen diesen Monat", substring = true))
        rule.onNodeWithText("Notfall-Entsperrungen diesen Monat", substring = true).assertIsDisplayed()
    }
}

