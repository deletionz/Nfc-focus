package app.nfcfocus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.nfcfocus.core.Event
import app.nfcfocus.core.Schedule
import app.nfcfocus.focusApp
import java.util.UUID

private val DAY_NAMES = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

fun describeDays(days: Set<Int>): String = when (days) {
    (1..7).toSet() -> "Täglich"
    (1..5).toSet() -> "Mo–Fr"
    setOf(6, 7) -> "Wochenende"
    else -> days.sorted().joinToString(", ") { DAY_NAMES[it - 1] }
}

@Composable
fun SchedulesScreen(modifier: Modifier) {
    val repo = LocalContext.current.focusApp.repo
    val state by repo.state.collectAsState()
    val (profile, picker) = rememberProfileSelection(state)
    val errors = rememberErrors()
    var editing by remember { mutableStateOf<Schedule?>(null) }

    Column(modifier.padding(horizontal = 20.dp)) {
        Spacer(Modifier.padding(top = 12.dp))
        Text("Zeitpläne", style = MaterialTheme.typography.headlineMedium)
        picker()
        if (!state.settings.features.schedules) {
            Text("Zeitpläne sind in den Einstellungen deaktiviert.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        Text("Während eines Zeitplans sind die Apps automatisch gesperrt. Ein Tag-Scan hebt das laufende Fenster auf.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.padding(top = 8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(profile.schedules, key = { it.id }) { s ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${formatMinuteOfDay(s.startMinute)} – ${formatMinuteOfDay(s.endMinute)}", style = MaterialTheme.typography.titleMedium)
                            Text(describeDays(s.days), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row {
                                TextButton(onClick = { editing = s }) { Text("Bearbeiten") }
                                TextButton(onClick = {
                                    errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(schedules = profile.schedules - s))))
                                }) { Text("Löschen") }
                            }
                        }
                        Switch(s.enabled, { en ->
                            errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(
                                schedules = profile.schedules.map { if (it.id == s.id) it.copy(enabled = en) else it }))))
                        })
                    }
                }
            }
            item {
                Button(onClick = { editing = Schedule(UUID.randomUUID().toString(), (1..5).toSet(), 22 * 60, 7 * 60) }) {
                    Text("Zeitplan hinzufügen")
                }
            }
        }
    }
    editing?.let { s ->
        ScheduleDialog(s, onDismiss = { editing = null }, onSave = { new ->
            editing = null
            val list = if (profile.schedules.any { it.id == new.id }) profile.schedules.map { if (it.id == new.id) new else it }
            else profile.schedules + new
            errors.from(repo.dispatch(Event.UpsertProfile(profile.copy(schedules = list))))
        })
    }
    ErrorDialog(errors)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScheduleDialog(initial: Schedule, onDismiss: () -> Unit, onSave: (Schedule) -> Unit) {
    var days by remember { mutableStateOf(initial.days) }
    var start by remember { mutableIntStateOf(initial.startMinute) }
    var end by remember { mutableIntStateOf(initial.endMinute) }
    var picking by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zeitplan") },
        text = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DAY_NAMES.forEachIndexed { i, n ->
                        val d = i + 1
                        FilterChip(selected = d in days, onClick = { days = if (d in days) days - d else days + d }, label = { Text(n) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = "start" }) { Text("Von ${formatMinuteOfDay(start)}") }
                    OutlinedButton(onClick = { picking = "end" }) { Text("Bis ${formatMinuteOfDay(end)}") }
                }
                if (end <= start) Text("Endet am Folgetag", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = days.isNotEmpty(), onClick = {
                onSave(initial.copy(days = days, startMinute = start, endMinute = end))
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )

    picking?.let { which ->
        val init = if (which == "start") start else end
        val tp = rememberTimePickerState(init / 60, init % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = null },
            text = { TimePicker(tp) },
            confirmButton = {
                TextButton(onClick = {
                    val m = tp.hour * 60 + tp.minute
                    if (which == "start") start = m else end = m
                    picking = null
                }) { Text("OK") }
            },
        )
    }
}
