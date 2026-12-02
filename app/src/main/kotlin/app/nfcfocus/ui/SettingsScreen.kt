package app.nfcfocus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.nfcfocus.BuildConfig
import app.nfcfocus.core.Event
import app.nfcfocus.core.FeatureFlags
import app.nfcfocus.core.Profile
import app.nfcfocus.focusApp
import java.util.UUID

private data class Flag(val title: String, val desc: String, val get: (FeatureFlags) -> Boolean,
                        val set: (FeatureFlags, Boolean) -> FeatureFlags, val ready: Boolean = true)

private val FLAGS = listOf(
    Flag("Timer-Sperre", "Apps für eine feste Dauer sperren – starten auf der Startseite", { it.timerLock }, { f, v -> f.copy(timerLock = v) }),
    Flag("Zeitpläne", "Automatische Sperre zu festen Zeiten", { it.schedules }, { f, v -> f.copy(schedules = v) }),
    Flag("Statistiken", "Streak, Fokuszeit, abgewehrte Öffnungen", { it.stats }, { f, v -> f.copy(stats = v) }),
    Flag("Mehrere Profile", "z. B. Arbeit, Schlafen – je eigener Tag", { it.multipleProfiles }, { f, v -> f.copy(multipleProfiles = v) }),
    Flag("Achtsamkeits-Pause", "Atempause vor dem Öffnen ausgewählter Apps", { it.mindfulPause }, { f, v -> f.copy(mindfulPause = v) }),
    Flag("Tageslimits", "Max. Minuten pro App und Tag", { it.dailyLimits }, { f, v -> f.copy(dailyLimits = v) }),
    Flag("Benachrichtigungs-Stille", "Benachrichtigungen gesperrter Apps kommen erst nach der Sperre", { it.notificationSilence }, { f, v -> f.copy(notificationSilence = v) }),
)

@Composable
fun SettingsScreen(modifier: Modifier, resumeTick: Int = 0) {
    val ctx = LocalContext.current
    val repo = ctx.focusApp.repo
    val state by repo.state.collectAsState()
    val errors = rememberErrors()
    var newProfile by remember { mutableStateOf(false) }
    val s = state.settings

    Column(modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.padding(top = 12.dp))
        Text("Einstellungen", style = MaterialTheme.typography.headlineMedium)
        Text("Funktionen", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
        FLAGS.forEach { f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.title)
                    Text(f.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = f.get(s.features), enabled = f.ready,
                    onCheckedChange = { v -> errors.from(repo.dispatch(Event.UpdateSettings(s.copy(features = f.set(s.features, v))))) },
                    modifier = Modifier.testTag("flag_${f.title}"),
                )
            }
        }
        if (s.features.notificationSilence && !app.nfcfocus.data.Permissions.notificationAccess(ctx)) {
            androidx.compose.material3.Card(colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.testTag("notif_access")) {
                Column(Modifier.padding(16.dp)) {
                    Text("Benachrichtigungs-Stille braucht Zugriff auf Benachrichtigungen.")
                    Text("Die App liest keine Inhalte – sie stellt nur Benachrichtigungen gesperrter Apps bis zum Sperr-Ende zurück.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        runCatching { ctx.startActivity(app.nfcfocus.data.Permissions.notificationAccessSettings(ctx)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { Text("Zugriff erteilen") }
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Notfall-Entsperrungen", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            app.nfcfocus.core.EmergencyPeriod.entries.forEach { per ->
                androidx.compose.material3.FilterChip(
                    selected = s.emergencyPeriod == per,
                    onClick = { errors.from(repo.dispatch(Event.UpdateSettings(s.copy(emergencyPeriod = per)))) },
                    label = { Text("pro ${per.label}") },
                    modifier = Modifier.testTag("period_${per.name}"),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                errors.from(repo.dispatch(Event.UpdateSettings(s.copy(emergencyUnlocksPerMonth = (s.emergencyUnlocksPerMonth - 1).coerceAtLeast(0)))))
            }) { Text("–") }
            Text("  ${s.emergencyUnlocksPerMonth}  ", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = {
                errors.from(repo.dispatch(Event.UpdateSettings(s.copy(emergencyUnlocksPerMonth = (s.emergencyUnlocksPerMonth + 1).coerceAtMost(10)))))
            }) { Text("+") }
        }
        Text("Erhöhen oder Zeitraum wechseln ist während einer Sperre nicht möglich. Neue Woche beginnt montags.",
            style = MaterialTheme.typography.bodySmall)

        if (s.features.multipleProfiles) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Profile", style = MaterialTheme.typography.titleMedium)
            state.profiles.forEach { p ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, Modifier.weight(1f))
                    if (state.profiles.size > 1) TextButton(onClick = { errors.from(repo.dispatch(Event.DeleteProfile(p.id))) }) { Text("Löschen") }
                }
            }
            OutlinedButton(onClick = { newProfile = true }) { Text("Profil hinzufügen") }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Version ${BuildConfig.VERSION_NAME}${if (BuildConfig.DEBUG) " (Debug / DEV-Tags)" else ""}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.padding(bottom = 24.dp))
    }

    if (newProfile) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newProfile = false },
            title = { Text("Neues Profil") },
            text = { OutlinedTextField(name, { name = it.take(24) }, label = { Text("Name") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    newProfile = false
                    errors.from(repo.dispatch(Event.UpsertProfile(Profile(UUID.randomUUID().toString(), name.trim()))))
                }) { Text("Anlegen") }
            },
            dismissButton = { TextButton(onClick = { newProfile = false }) { Text("Abbrechen") } },
        )
    }
    ErrorDialog(errors)
}
