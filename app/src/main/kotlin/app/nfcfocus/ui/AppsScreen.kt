package app.nfcfocus.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.nfcfocus.core.Event
import app.nfcfocus.data.AppCatalog
import app.nfcfocus.data.AppEntry
import app.nfcfocus.focusApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppsScreen(modifier: Modifier, embedded: Boolean = false) {
    val ctx = LocalContext.current
    val repo = ctx.focusApp.repo
    val state by repo.state.collectAsState()
    val (profile, picker) = rememberProfileSelection(state)
    val errors = rememberErrors()
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { AppCatalog.launcherApps(ctx) } }
    val locked = repo.engine.lockStatus(state, profile, repo.now()) != null
    var options by remember { mutableStateOf<AppEntry?>(null) }

    Column(modifier.padding(horizontal = 16.dp)) {
        if (!embedded) {
            Spacer(Modifier.padding(top = 8.dp))
            Text("Apps sperren", style = MaterialTheme.typography.headlineMedium)
            picker()
        }
        val minimal = state.settings.features.minimalMode && profile.minimalMode
        if (state.settings.features.minimalMode && !embedded) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                FilterChip(!profile.minimalMode, {
                    errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(minimalMode = false))))
                }, { Text("Sperrliste") }, modifier = Modifier.testTag("mode_list"))
                FilterChip(profile.minimalMode, {
                    // Beim ersten Einschalten typische Basis-Apps vorschlagen (nur installierte)
                    val suggestions = if (profile.allowedPackages.isEmpty())
                        apps.orEmpty().map { it.pkg }.filter { it in AppCatalog.MINIMAL_SUGGESTIONS }.toSet() else profile.allowedPackages
                    errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(minimalMode = true, allowedPackages = suggestions))))
                }, { Text("Minimal-Modus") }, modifier = Modifier.testTag("mode_minimal"))
            }
        }
        Text(
            if (minimal) "Minimal-Modus: Während der Sperre ist ALLES gesperrt außer den angehakten Apps. Telefon, Einstellungen und Startbildschirm gehen immer."
            else "Angehakte Apps werden während der Sperre blockiert.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (locked) Text(
            if (minimal) "Profil ist gesperrt – erlaubte Apps können nur entfernt werden." else "Profil ist gesperrt – Apps können nur hinzugefügt werden.",
            color = MaterialTheme.colorScheme.error)
        OutlinedTextField(query, { query = it }, label = { Text("Suchen") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
        val list = apps
        if (list == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else {
            val marked = if (minimal) profile.allowedPackages else profile.blockedPackages
            // Angehakte oben, dann alphabetisch
            val shown = list.filter { query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true) }
                .sortedWith(compareByDescending<AppEntry> { it.pkg in marked }.thenBy { it.label.lowercase() })
            LazyColumn(Modifier.testTag("applist")) {
                if (minimal) item { Text("Erlaubt während der Sperre:", style = MaterialTheme.typography.titleSmall) }
                items(shown, key = { it.pkg }) { a ->
                    val checked = a.pkg in marked
                    fun toggle() {
                        val updated = if (minimal) {
                            profile.copy(allowedPackages = if (checked) profile.allowedPackages - a.pkg else profile.allowedPackages + a.pkg)
                        } else {
                            profile.copy(blockedPackages = if (checked) profile.blockedPackages - a.pkg else profile.blockedPackages + a.pkg)
                        }
                        errors.from(repo.dispatch(Event.UpsertProfile(updated)))
                    }
                    Row(Modifier.fillMaxWidth().clickable { toggle() }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val bmp = remember(a.pkg) { a.icon?.let { runCatching { it.toBitmap(96, 96).asImageBitmap() }.getOrNull() } }
                        if (bmp != null) Image(bmp, null, Modifier.size(40.dp)) else Spacer(Modifier.size(40.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.label)
                            Text(a.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val f = state.settings.features
                        if (f.dailyLimits || f.mindfulPause) {
                            val lim = profile.dailyLimitsMinutes[a.pkg]
                            val pause = a.pkg in profile.mindfulPausePackages
                            if (lim != null) Text("${lim}m", style = MaterialTheme.typography.labelSmall)
                            if (pause) Icon(Icons.Filled.SelfImprovement, "Pause", Modifier.size(18.dp))
                            IconButton(onClick = { options = a }) { Icon(Icons.Filled.Tune, "Optionen") }
                        }
                        Checkbox(checked, { toggle() })
                    }
                }
            }
        }
    }
    options?.let { a ->
        AppOptionsDialog(
            label = a.label,
            limit = profile.dailyLimitsMinutes[a.pkg],
            pause = a.pkg in profile.mindfulPausePackages,
            showLimit = state.settings.features.dailyLimits,
            showPause = state.settings.features.mindfulPause,
            onDismiss = { options = null },
            onSave = { lim, pause ->
                options = null
                val limits = if (lim == null) profile.dailyLimitsMinutes - a.pkg else profile.dailyLimitsMinutes + (a.pkg to lim)
                val pauses = if (pause) profile.mindfulPausePackages + a.pkg else profile.mindfulPausePackages - a.pkg
                errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(dailyLimitsMinutes = limits, mindfulPausePackages = pauses))))
            },
        )
    }
    ErrorDialog(errors)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppOptionsDialog(
    label: String, limit: Int?, pause: Boolean, showLimit: Boolean, showPause: Boolean,
    onDismiss: () -> Unit, onSave: (Int?, Boolean) -> Unit,
) {
    var lim by remember { mutableStateOf(limit) }
    var p by remember { mutableStateOf(pause) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Column {
                if (showLimit) {
                    Text("Tageslimit", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf<Int?>(null, 5, 15, 30, 60, 90, 120).forEach { m ->
                            FilterChip(selected = lim == m, onClick = { lim = m }, label = { Text(m?.let { "$it min" } ?: "Aus") })
                        }
                    }
                }
                if (showPause) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Achtsamkeits-Pause vor dem Öffnen", Modifier.weight(1f))
                    Switch(p, { p = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(lim, p) }) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
