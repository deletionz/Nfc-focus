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
            FocusHero(
                name = if (state.profiles.size > 1) p.name else null,
                status = status, appCount = p.blockedPackages.size, hasTag = state.tags.isNotEmpty(), now = now,
                showTimer = status == null && state.settings.features.timerLock,
                onTimer = { timerDialog = true },
                modifier = Modifier.testTag("status_${p.id}"),
            )
        }

        if (state.settings.features.stats) item {
            StatRow(FocusStats(
                repo.engine.focusMillisToday(state, now), repo.engine.currentStreak(state, now),
                repo.engine.blockedAttemptsToday(state, now)))
        }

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
            Text("Notfall-Entsperrungen diesen Monat: ${repo.engine.emergencyRemaining(state, now)} übrig",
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
@Composable
fun FocusHero(
    name: String?, status: app.nfcfocus.core.LockStatus?, appCount: Int, hasTag: Boolean, now: Long,
    showTimer: Boolean, onTimer: () -> Unit, modifier: Modifier = Modifier,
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
                    LockReason.TIMER -> "Timer-Sperre · $appCount Apps gesperrt"
                    LockReason.SCHEDULE -> "Zeitplan · $appCount Apps gesperrt"
                    LockReason.DAILY_LIMIT -> "wieder frei ab Mitternacht"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showTimer) {
                Spacer(Modifier.height(20.dp))
                Button(onClick = onTimer, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Timer-Sperre starten") }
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

@Composable
private fun TimerDialog(serviceOff: Boolean, onDismiss: () -> Unit, onStart: (Int) -> Unit) {
    val options = listOf(15, 30, 60, 120, 240, 480)
    var sel by remember { mutableStateOf(60) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Timer-Sperre") },
        text = {
            Column {
                if (serviceOff) Text("⚠ Der Sperrdienst ist aus – ohne ihn werden keine Apps blockiert. Erst unter „Einrichtung“ aktivieren.",
                    color = MaterialTheme.colorScheme.error)
                Text("Früher entsperren geht nur mit dem Tag oder einer Notfall-Entsperrung.")
                Spacer(Modifier.padding(top = 8.dp))
                options.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { m ->
                            FilterChip(selected = sel == m, onClick = { sel = m },
                                label = { Text(if (m < 60) "$m min" else "${m / 60} h") })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onStart(sel) }) { Text("Starten") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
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
