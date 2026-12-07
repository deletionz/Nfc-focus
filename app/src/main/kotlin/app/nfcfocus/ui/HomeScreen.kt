package app.nfcfocus.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.nfcfocus.core.Effect
import app.nfcfocus.core.Event
import app.nfcfocus.core.LockReason
import app.nfcfocus.data.Permissions
import app.nfcfocus.focusApp
import app.nfcfocus.block.FocusStats
import app.nfcfocus.block.StatRow
import app.nfcfocus.nfc.PairingRequest
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(modifier: Modifier, resumeTick: Int, onError: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.focusApp
    val repo = app.repo
    val state by repo.state.collectAsState()
    val pairing by app.tags.pairing.collectAsState()
    // Minütlich neu rendern (Timer/Zeitpläne)
    var now by remember { mutableLongStateOf(repo.now()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = repo.now(); repo.dispatch(Event.Tick) } }
    LaunchedEffect(resumeTick) { now = repo.now() }
    var timerDialog by remember { mutableStateOf(false) }
    var pairDialog by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LazyColumn(modifier.padding(horizontal = 20.dp).testTag("home"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Spacer(Modifier.height(12.dp))
            Text(greeting(now).uppercase(), style = SectionLabel)
            Spacer(Modifier.height(4.dp))
            Text("Dein Fokus", style = MaterialTheme.typography.headlineMedium)
        }

        // Sperre aktiv, aber Dienst aus -> es wird NICHTS blockiert. Muss unübersehbar sein.
        val anyLocked = state.profiles.any { repo.engine.lockStatus(state, it, now) != null }
        if (anyLocked && !Permissions.accessibilityEnabled(ctx)) item(key = "svc-warn-$resumeTick") {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().testTag("service_warning")) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("Sperrdienst ist aus", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Eine Sperre ist aktiv, aber Apps werden gerade NICHT blockiert.")
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { open(ctx, Permissions.accessibilitySettings()) }) { Text("Sperrdienst aktivieren") }
                }
            }
        }

        items(state.profiles.size) { i ->
            val p = state.profiles[i]
            val status = repo.engine.lockStatus(state, p, now)
            // Restzeit-Ring: Timer (Start..Ende) oder Zeitplan-Fenster
            val range = when (status?.reason) {
                LockReason.TIMER -> state.runtimeOf(p.id).manualLock?.let { ml -> ml.until?.let { ml.startedAt to it } }
                LockReason.SCHEDULE -> repo.engine.activeWindow(p, now)
                else -> null
            }
            FocusHero(
                remaining = range?.let { (start, end) -> RemainingTime(end - now, end - start) },
                name = if (state.profiles.size > 1) p.name else null,
                status = status,
                appCount = if (status?.reason == LockReason.SCHEDULE) repo.engine.scheduledApps(state, p, now).size else p.blockedPackages.size, hasTag = state.tags.isNotEmpty(), now = now,
                showTimer = status == null && state.settings.features.timerLock,
                onTimer = { timerDialog = true },
                onQuick = { min ->
                    // Sperrdienst aus -> Sheet mit Warnung statt stillem Start
                    if (!Permissions.accessibilityEnabled(ctx)) timerDialog = true
                    else message = repo.dispatch(Event.StartTimer(p.id, min)).effects
                        .filterIsInstance<Effect.Error>().firstOrNull()?.message
                },
                modifier = Modifier.testTag("status_${p.id}"),
            )
        }

        if (state.settings.features.stats) item {
            StatRow(FocusStats(
                repo.engine.focusMillisToday(state, now), repo.engine.currentStreak(state, now),
                repo.engine.blockedAttemptsToday(state, now)))
        }
        if (state.settings.features.stats) item { WeekChart(repo.engine.focusByDay(state, now)) }

        item(key = "setup-$resumeTick") { SetupCard(ctx, state.profiles.any { it.blockedPackages.isNotEmpty() }, state.tags.isNotEmpty()) }

        item {
            Text("TAGS", style = SectionLabel, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(20.dp)) {
                    if (state.tags.isEmpty()) Text("Noch kein Tag gekoppelt.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.tags.forEach { t ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Nfc, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.label, style = MaterialTheme.typography.titleMedium)
                                Text("Original-Tag #${t.serial ?: "–"}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = {
                                val out = repo.dispatch(Event.UnpairTag(t.id))
                                message = out.effects.filterIsInstance<Effect.Error>().firstOrNull()?.message
                            }) { Text("Entfernen", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (pairing != null) {
                        Text("Halte jetzt den Tag ans Handy …", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { app.tags.cancelPairing() }) { Text("Abbrechen") }
                    } else {
                        OutlinedButton(onClick = { pairDialog = true }, modifier = Modifier.testTag("pair")) {
                            Text(if (state.tags.isEmpty()) "Tag koppeln" else "Weiteren Tag koppeln")
                        }
                    }
                }
            }
        }
        item {
            Text("Notfall-Entsperrungen ${state.settings.emergencyPeriod.current}: ${repo.engine.emergencyRemaining(state, now)} übrig",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 24.dp))
        }
    }

    if (timerDialog) TimerDialog(
        serviceOff = !Permissions.accessibilityEnabled(ctx),
        onDismiss = { timerDialog = false },
        onStart = { min ->
            timerDialog = false
            val out = repo.dispatch(Event.StartTimer(state.profiles.first().id, min))
            message = out.effects.filterIsInstance<Effect.Error>().firstOrNull()?.message
        },
    )
    if (pairDialog) PairDialog(
        profiles = state.profiles.map { it.id to it.name },
        defaultLabel = "Tag ${state.tags.size + 1}",
        onDismiss = { pairDialog = false },
        onPair = { pid, label -> pairDialog = false; app.tags.startPairing(PairingRequest(pid, label)) },
    )
    message?.let { m ->
        AlertDialog(onDismissRequest = { message = null }, confirmButton = { TextButton({ message = null }) { Text("OK") } },
            text = { Text(m) })
    }
}

private fun greeting(now: Long): String = when (java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).hour) {
    in 5..10 -> "Guten Morgen"
    in 11..17 -> "Hallo"
    in 18..22 -> "Guten Abend"
    else -> "Gute Nacht"
}

/** Große Status-Karte: auf einen Blick, ob und bis wann gesperrt ist. */
/** Verbleibende Sperrzeit für den Ring. */
data class RemainingTime(val leftMs: Long, val totalMs: Long) {
    val fraction: Float get() = if (totalMs <= 0) 0f else (leftMs.toFloat() / totalMs).coerceIn(0f, 1f)
}

@Composable
private fun RemainingRing(r: RemainingTime) {
    Box(Modifier.size(92.dp).testTag("ring"), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(
            progress = { r.fraction }, modifier = Modifier.size(92.dp), strokeWidth = 6.dp,
            color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val min = (r.leftMs + 59_999) / 60_000
            Text(if (min >= 60) "%d:%02d".format(min / 60, min % 60) else "$min", style = MaterialTheme.typography.titleLarge)
            Text(if (min >= 60) "Std." else "Min.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun FocusHero(
    remaining: RemainingTime? = null,
    name: String?, status: app.nfcfocus.core.LockStatus?, appCount: Int, hasTag: Boolean, now: Long,
    showTimer: Boolean, onTimer: () -> Unit, onQuick: (Int) -> Unit = {}, modifier: Modifier = Modifier,
) {
    val locked = status != null
    Card(
        modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = if (locked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, null, Modifier.size(18.dp),
                    tint = if (locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text((name ?: if (locked) "Fokus aktiv" else "Bereit").uppercase(), style = SectionLabel,
                    color = if (locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
            Text(
                when (status?.reason) {
                    null -> "Alles frei"
                    LockReason.TAG -> "Gesperrt"
                    LockReason.TIMER, LockReason.SCHEDULE -> "bis ${formatTime(status.until, now)}"
                    LockReason.DAILY_LIMIT -> "Limit erreicht"
                },
                style = MaterialTheme.typography.displaySmall,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when (status?.reason) {
                    null -> if (appCount == 0) "Noch keine Apps ausgewählt" else "$appCount ${if (appCount == 1) "App" else "Apps"} in der Sperrliste"
                    LockReason.TAG -> "bis du deinen Tag wieder antippst"
                    LockReason.TIMER -> "Timer · $appCount ${if (appCount == 1) "App" else "Apps"}"
                    LockReason.SCHEDULE -> "Zeitplan · $appCount ${if (appCount == 1) "App" else "Apps"}"
                    LockReason.DAILY_LIMIT -> "wieder frei ab Mitternacht"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            }
            if (remaining != null) { Spacer(Modifier.width(12.dp)); RemainingRing(remaining) }
            }
            if (showTimer) {
                Spacer(Modifier.height(20.dp))
                Text("FOKUS STARTEN", style = SectionLabel)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(25 to "25 min", 60 to "1 h", 120 to "2 h").forEach { (min, label) ->
                        androidx.compose.material3.FilledTonalButton(onClick = { onQuick(min) },
                            modifier = Modifier.weight(1f).height(52.dp).testTag("quick_$min"),
                            colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) { Text(label) }
                    }
                }
                TextButton(onClick = onTimer, modifier = Modifier.fillMaxWidth().testTag("timer_more")) { Text("Andere Dauer …") }
                if (hasTag) Text("oder Tag antippen", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SetupCard(ctx: Context, hasApps: Boolean, hasTag: Boolean) {
    val steps = listOf(
        Triple("NFC einschalten", Permissions.nfcEnabled(ctx), Permissions.nfcSettings()),
        Triple("Sperrdienst (Bedienungshilfe) aktivieren", Permissions.accessibilityEnabled(ctx), Permissions.accessibilitySettings()),
        Triple("Akku: „Nicht eingeschränkt“", Permissions.batteryUnrestricted(ctx), Permissions.batterySettings(ctx)),
        Triple("Sperre deckt ganzen Bildschirm ab („Über anderen Apps“)", Permissions.overlayAllowed(ctx), Permissions.overlaySettings(ctx)),
        Triple("Apps zum Sperren auswählen", hasApps, null),
        Triple("Tag koppeln", hasTag, null),
    )
    if (steps.all { it.second }) return
    val doneCount = steps.count { it.second }
    Text("EINRICHTUNG · $doneCount VON ${steps.size} ERLEDIGT", style = SectionLabel, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().testTag("setup")) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            // Nur offene Schritte – Erledigtes lenkt nur ab
            steps.filterNot { it.second }.forEach { (label, _, intent) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(MaterialTheme.colorScheme.secondary))
                    Spacer(Modifier.width(14.dp))
                    Text(label, Modifier.weight(1f))
                    if (intent != null) TextButton(onClick = { open(ctx, intent) }) { Text("Öffnen") }
                }
            }
            if (!Permissions.accessibilityEnabled(ctx)) {
                Text(
                    "Schalter ausgegraut? App-Info → ⋮ oben rechts → „Eingeschränkte Einstellungen zulassen“, dann erneut versuchen.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                TextButton(onClick = { open(ctx, Permissions.appDetails(ctx)) }) { Text("App-Info öffnen") }
            }
        }
    }
}

private fun open(ctx: Context, i: Intent) = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TimerDialog(serviceOff: Boolean, onDismiss: () -> Unit, onStart: (Int) -> Unit) {
    // Bis 8 h + "Bis …" (Uhrzeit) für lange Arbeitsblöcke
    val options = listOf(15, 25, 30, 45, 60, 90, 120, 180, 240, 360, 480)
    var sel by remember { mutableStateOf(60) }
    var untilClock by remember { mutableStateOf<Pair<Int, Int>?>(null) } // gewählte Uhrzeit (h, min)
    var pickTime by remember { mutableStateOf(false) }
    val minutes = untilClock?.let { (h, m) -> minutesUntilClock(System.currentTimeMillis(), h, m) } ?: sel
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Direkt ganz öffnen – sonst liegt "Fokus starten" unter dem Bildschirmrand
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = 24.dp).padding(bottom = 24.dp).testTag("timer_sheet")) {
            Text("Wie lange willst du fokussieren?", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text("Früher entsperren geht nur mit dem Tag oder einer Notfall-Entsperrung.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (serviceOff) {
                Spacer(Modifier.height(8.dp))
                Text("Der Sperrdienst ist aus – ohne ihn werden keine Apps blockiert. Erst unter „Einrichtung“ aktivieren.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(20.dp))
            (options.map<Int, Int?> { it } + listOf<Int?>(null)).chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                    row.forEach { m ->
                        val selected = if (m == null) untilClock != null else untilClock == null && sel == m
                        Box(
                            Modifier.weight(1f).height(64.dp).clip(MaterialTheme.shapes.medium)
                                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { if (m == null) pickTime = true else { sel = m; untilClock = null } }
                                .testTag(if (m == null) "dur_until" else "dur_$m"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                when {
                                    m == null -> untilClock?.let { (h, mm) -> "bis %02d:%02d".format(h, mm) } ?: "Bis …"
                                    m < 60 -> "$m min"
                                    m % 60 == 0 -> "${m / 60} h"
                                    else -> "${m / 60}:${"%02d".format(m % 60)} h"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Gesperrt bis ${formatTime(System.currentTimeMillis() + minutes * 60_000L)} · ${formatDuration(minutes * 60_000L)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { onStart(minutes) }, modifier = Modifier.fillMaxWidth().height(56.dp).testTag("timer_start")) {
                Text("Fokus starten")
            }
        }
    }
    if (pickTime) {
        val start = java.time.LocalTime.now().plusHours(2).withMinute(0)
        val tp = androidx.compose.material3.rememberTimePickerState(
            untilClock?.first ?: start.hour, untilClock?.second ?: 0, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text("Gesperrt bis …") },
            text = { androidx.compose.material3.TimePicker(tp) },
            confirmButton = { TextButton(onClick = { untilClock = tp.hour to tp.minute; pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Abbrechen") } },
        )
    }
}

/** Minuten bis zur nächsten Uhrzeit [hour]:[minute] (heute oder morgen), mindestens 1. Wanduhr-basiert (DST-sicher). */
fun minutesUntilClock(nowMs: Long, hour: Int, minute: Int, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Int {
    val now = java.time.Instant.ofEpochMilli(nowMs).atZone(zone)
    var target = now.toLocalDate().atTime(hour, minute).atZone(zone)
    if (!target.isAfter(now)) target = target.plusDays(1)
    return ((target.toInstant().toEpochMilli() - nowMs + 59_999) / 60_000).toInt().coerceAtLeast(1)
}

@Composable
private fun PairDialog(profiles: List<Pair<String, String>>, defaultLabel: String, onDismiss: () -> Unit, onPair: (String, String) -> Unit) {
    var label by remember { mutableStateOf(defaultLabel) }
    var profile by remember { mutableStateOf(profiles.first().first) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tag koppeln") },
        text = {
            Column {
                OutlinedTextField(label, { label = it.take(30) }, label = { Text("Name, z. B. Schreibtisch") }, singleLine = true)
                if (profiles.size > 1) {
                    Spacer(Modifier.padding(top = 8.dp)); Text("Profil:")
                    profiles.forEach { (id, name) -> FilterChip(selected = profile == id, onClick = { profile = id }, label = { Text(name) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPair(profile, label.ifBlank { defaultLabel }) }) { Text("Weiter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
