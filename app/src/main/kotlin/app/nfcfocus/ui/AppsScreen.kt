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
import androidx.compose.material.icons.filled.NotificationsActive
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

    Column(modifier.padding(horizontal = 20.dp)) {
        if (!embedded) {
            Spacer(Modifier.padding(top = 12.dp))
            Text("Apps sperren", style = MaterialTheme.typography.headlineMedium)
            picker()
        }
        if (locked) Text("Profil ist gesperrt – Apps können nur hinzugefügt werden.", color = MaterialTheme.colorScheme.error)
        OutlinedTextField(query, { query = it }, label = { Text("Suchen") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
        val list = apps
        if (list == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else {
            // Gesperrte oben, dann alphabetisch
            val shown = list.filter { query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true) }
                .sortedWith(compareByDescending<AppEntry> { it.pkg in profile.blockedPackages }.thenBy { it.label.lowercase() })
            fun androidx.compose.foundation.lazy.LazyListScope.appRows(list: List<AppEntry>) {
                items(list, key = { it.pkg }) { a ->
                    val checked = a.pkg in profile.blockedPackages
                    fun toggle() {
                        val pkgs = if (checked) profile.blockedPackages - a.pkg else profile.blockedPackages + a.pkg
                        errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(blockedPackages = pkgs))))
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
                        val silenceOption = f.notificationSilence && checked
                        if (f.dailyLimits || f.mindfulPause || silenceOption) {
                            val lim = profile.dailyLimitsMinutes[a.pkg]
                            val pause = a.pkg in profile.mindfulPausePackages
                            if (lim != null) Text("${lim}m", style = MaterialTheme.typography.labelSmall)
                            if (pause) Icon(Icons.Filled.SelfImprovement, "Pause", Modifier.size(18.dp))
                            // Glocke = Benachrichtigungen kommen trotz Sperre durch
                            if (silenceOption && a.pkg in profile.notificationsAllowed) Icon(
                                Icons.Filled.NotificationsActive, "Benachrichtigungen erlaubt",
                                Modifier.size(18.dp).testTag("bell_${a.pkg}"), tint = MaterialTheme.colorScheme.secondary)
                            IconButton(onClick = { options = a }, modifier = Modifier.testTag("opts_${a.pkg}")) { Icon(Icons.Filled.Tune, "Optionen") }
                        }
                        Checkbox(checked, { toggle() })
                    }
                }
            }
            val (marked, rest) = shown.partition { it.pkg in profile.blockedPackages }
            LazyColumn(Modifier.testTag("applist")) {
                if (marked.isNotEmpty()) item(key = "h_locked") {
                    Text("GESPERRT · ${marked.size}", style = SectionLabel, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                }
                appRows(marked)
                item(key = "h_all") {
                    Text(if (marked.isEmpty()) "ALLE APPS" else "WEITERE APPS", style = SectionLabel,
                        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                }
                appRows(rest)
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
            silence = a.pkg !in profile.notificationsAllowed,
            showSilence = state.settings.features.notificationSilence && a.pkg in profile.blockedPackages,
            onDismiss = { options = null },
            onSave = { lim, pause, silence ->
                options = null
                val limits = if (lim == null) profile.dailyLimitsMinutes - a.pkg else profile.dailyLimitsMinutes + (a.pkg to lim)
                val pauses = if (pause) profile.mindfulPausePackages + a.pkg else profile.mindfulPausePackages - a.pkg
                val allowed = if (silence) profile.notificationsAllowed - a.pkg else profile.notificationsAllowed + a.pkg
                errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(
                    dailyLimitsMinutes = limits, mindfulPausePackages = pauses, notificationsAllowed = allowed))))
            },
        )
    }
    ErrorDialog(errors)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppOptionsDialog(
    label: String, limit: Int?, pause: Boolean, showLimit: Boolean, showPause: Boolean,
    silence: Boolean, showSilence: Boolean,
    onDismiss: () -> Unit, onSave: (Int?, Boolean, Boolean) -> Unit,
) {
    var lim by remember { mutableStateOf(limit) }
    var p by remember { mutableStateOf(pause) }
    var sil by remember { mutableStateOf(silence) }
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
                if (showSilence) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Benachrichtigungen während der Sperre zurückhalten")
                        Text(if (sil) "Kommen erst nach der Sperre" else "Kommen trotz Sperre sofort durch",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(sil, { sil = it }, modifier = Modifier.testTag("silence_switch"))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(lim, p, sil) }, modifier = Modifier.testTag("options_save")) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
