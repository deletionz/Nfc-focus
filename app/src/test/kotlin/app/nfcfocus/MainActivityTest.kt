package app.nfcfocus

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)

class MainActivityTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun `start zeigt Einrichtung und Koppeln`() {
        rule.onNodeWithTag("setup").assertIsDisplayed()
        rule.onNodeWithText("Tag koppeln", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("home").performScrollToNode(hasTestTag("pair"))
        rule.onNodeWithTag("pair").performClick()
        rule.onNodeWithText("Weiter").performClick()
        rule.onNodeWithText("Halte jetzt den Tag ans Handy …").assertIsDisplayed()
    }

    @Test fun `alle Tabs rendern`() {
        rule.onNodeWithTag("tab_1").performClick()
        rule.onNodeWithText("Apps sperren").assertIsDisplayed()
        rule.onNodeWithTag("tab_2").performClick()
        rule.onNodeWithText("Zeitplan hinzufügen").performClick()
        rule.onNodeWithText("Speichern").performClick()
        rule.onNodeWithText("22:00 – 07:00").assertIsDisplayed()
        rule.onNodeWithTag("tab_3").performClick()
        rule.onNodeWithText("Funktionen").assertIsDisplayed()
    }
}
