package app.nfcfocus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import app.nfcfocus.core.Event
import app.nfcfocus.data.Permissions
import app.nfcfocus.nfc.NfcReader
import app.nfcfocus.ui.FocusTheme
import app.nfcfocus.ui.MainScreen

class MainActivity : ComponentActivity() {
    private lateinit var reader: NfcReader
    /** Erhöht sich bei jedem onResume -> UI prüft Berechtigungen neu. */
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Immer dunkel: helle Statusleisten-Symbole auf dunklem Grund
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        reader = NfcReader(this) { /* Ergebnis kommt über TagProcessor.lastResult in die UI */ }
        setContent { FocusTheme { MainScreen(resumeTick.intValue) } }
    }

    override fun onResume() {
        super.onResume()
        reader.enable()
        resumeTick.intValue++
        // Soft-Schutz: Dienst während Sperre abgeschaltet -> Streak-Bruch
        if (!Permissions.accessibilityEnabled(this)) focusApp.repo.dispatch(Event.BypassDetected)
    }

    override fun onPause() {
        reader.disable()
        super.onPause()
    }
}
