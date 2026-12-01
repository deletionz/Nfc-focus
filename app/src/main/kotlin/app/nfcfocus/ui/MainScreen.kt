package app.nfcfocus.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import app.nfcfocus.focusApp

private data class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val TABS = listOf(
    Tab("Start", Icons.Filled.Home), Tab("Apps", Icons.Filled.Apps),
    Tab("Zeitpläne", Icons.Filled.Schedule), Tab("Einstellungen", Icons.Filled.Settings),
)

@Composable
fun MainScreen(resumeTick: Int) {
    val app = LocalContext.current.focusApp
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val result by app.tags.lastResult.collectAsState()
    val appState by app.repo.state.collectAsState()
    var celebration by remember { androidx.compose.runtime.mutableStateOf<Celebration?>(null) }
    LaunchedEffect(result) {
        val r = result ?: return@LaunchedEffect
        app.tags.clearResult()
        // Sperren/Entsperren bekommt einen eigenen Moment, alles andere eine kurze Meldung
        r.toCelebration()?.let { celebration = it } ?: snackbar.showSnackbar(r.message)
    }
    celebration?.let { c ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { celebration = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) { ScanCelebration(c, onDone = { celebration = null }) }
    }
    if (!appState.settings.onboardingDone) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad -> OnboardingScreen(resumeTick, Modifier.padding(pad)) }
        return
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(t.icon, null) }, label = { Text(t.label) },
                        modifier = Modifier.testTag("tab_$i"),
                    )
                }
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        when (tab) {
            0 -> HomeScreen(m, resumeTick, onError = { })
            1 -> AppsScreen(m)
            2 -> SchedulesScreen(m)
            3 -> androidx.compose.runtime.key(resumeTick) { SettingsScreen(m, resumeTick) }
        }
    }
}
