package app.nfcfocus.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.nfcfocus.core.Event
import app.nfcfocus.data.Permissions
import app.nfcfocus.focusApp
import app.nfcfocus.R
import app.nfcfocus.nfc.PairingRequest

enum class OnboardingStep { WELCOME, ACCESSIBILITY, BATTERY, OVERLAY, NFC, APPS, TAG, DONE }

/** Erster noch offener Schritt – damit die Einrichtung nach Rückkehr aus den Einstellungen dort weitermacht. */
fun firstOpenStep(accessibility: Boolean, battery: Boolean, nfc: Boolean, hasApps: Boolean, overlay: Boolean = true): OnboardingStep = when {
    !accessibility -> OnboardingStep.ACCESSIBILITY
    !battery -> OnboardingStep.BATTERY
    !overlay -> OnboardingStep.OVERLAY
    !nfc -> OnboardingStep.NFC
    !hasApps -> OnboardingStep.APPS
    else -> OnboardingStep.TAG
}

private val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

@Composable
fun OnboardingScreen(resumeTick: Int, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.focusApp
    val state by app.repo.state.collectAsState()
    val pairing by app.tags.pairing.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val current = OnboardingStep.entries[step]

    val acc = Permissions.accessibilityEnabled(ctx)
    val bat = Permissions.batteryUnrestricted(ctx)
    val nfc = Permissions.nfcEnabled(ctx)
    val ovl = Permissions.overlayAllowed(ctx)
    val hasApps = state.profiles.any { it.blockedPackages.isNotEmpty() }

    // Zurück aus den Einstellungen: erledigte Schritte automatisch überspringen
    LaunchedEffect(resumeTick, acc, bat, nfc, ovl) {
        if (current == OnboardingStep.ACCESSIBILITY && acc) step++
        if (OnboardingStep.entries[step] == OnboardingStep.BATTERY && bat) step++
        if (OnboardingStep.entries[step] == OnboardingStep.OVERLAY && ovl) step++
        if (OnboardingStep.entries[step] == OnboardingStep.NFC && nfc) step++
    }
    LaunchedEffect(state.tags.size) { if (current == OnboardingStep.TAG && state.tags.isNotEmpty()) step++ }

    fun finish() = app.repo.dispatch(Event.UpdateSettings(state.settings.copy(onboardingDone = true)))
    fun next() { step = (step + 1).coerceAtMost(OnboardingStep.entries.lastIndex) }

    Column(modifier.fillMaxSize().padding(horizontal = 24.dp).testTag("onboarding")) {
        Spacer(Modifier.height(16.dp))
        LinearProgressIndicator(progress = { step / (OnboardingStep.entries.size - 1f) }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (current) {
                    OnboardingStep.WELCOME -> Page(Icons.Filled.Lock, "Willkommen",
                        "Diese App sperrt Apps, die dich ablenken. Entsperren geht nur, wenn du deinen NFC-Tag ans Handy hältst – " +
                            "leg ihn dorthin, wo du nicht ständig bist.\n\nDie Einrichtung dauert etwa 2 Minuten.") {
                        Button(onClick = { step = firstOpenStep(acc, bat, nfc, hasApps, ovl).ordinal },
                            modifier = Modifier.fillMaxWidth().testTag("ob_start")) { Text("Los geht's") }
                        TextButton(onClick = { finish() }, modifier = Modifier.testTag("ob_skip")) { Text("Einrichtung überspringen") }
                    }

                    OnboardingStep.ACCESSIBILITY -> Page(Icons.Filled.Accessibility, "Sperrdienst aktivieren",
                        "Damit gesperrte Apps blockiert werden können, nutzt die App die Android-Bedienungshilfe.") {
                        // Gut sichtbare Offenlegung (Google-Play-Pflicht vor dem Aktivieren)
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Text(
                                "Was die App damit macht:\n• erkennt, welche App gerade geöffnet wird\n• legt bei gesperrten Apps den Sperrbildschirm darüber\n\n" +
                                    "Was sie NICHT macht:\n• keine Bildschirminhalte lesen\n• keine Eingaben oder Passwörter erfassen\n• keine Daten senden – alles bleibt auf dem Gerät",
                                Modifier.padding(16.dp),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        if (acc) Done("Sperrdienst ist aktiv") else {
                            Button(onClick = { open(ctx, Permissions.accessibilitySettings()) }, modifier = Modifier.fillMaxWidth().testTag("ob_acc")) {
                                Text("Zustimmen & Einstellungen öffnen")
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (isSamsung) "Dort: Installierte Apps → „${ctx.getString(R.string.accessibility_label)}“ → einschalten → Zulassen."
                                else "Dort: „${ctx.getString(R.string.accessibility_label)}“ auswählen → einschalten → Zulassen.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(16.dp))
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("Meldung „Eingeschränkte Einstellung“ oder Schalter grau?", style = MaterialTheme.typography.titleSmall)
                                    Text("1. Meldung schließen\n2. Unten auf „App-Info öffnen“ tippen\n3. Oben rechts ⋮ → „Eingeschränkte Einstellungen zulassen“\n4. Zurück und nochmal „Einstellungen öffnen“")
                                    if (isSamsung) Text("Kein Eintrag unter ⋮? Einstellungen → Sicherheit und Datenschutz → „Auto Blocker“ kurz ausschalten.",
                                        style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { open(ctx, Permissions.appDetails(ctx)) }) { Text("App-Info öffnen") }
                                }
                            }
                        }
                    }

                    OnboardingStep.BATTERY -> Page(Icons.Filled.BatteryFull, "Im Hintergrund aktiv bleiben",
                        "Android beendet Apps im Hintergrund, um Akku zu sparen – dann würde die Sperre aussetzen. " +
                            "Erlaube der App, aktiv zu bleiben. Der Akkuverbrauch ist minimal.") {
                        if (bat) Done("Erledigt") else {
                            Button(onClick = { open(ctx, Permissions.batterySettings(ctx)) }, modifier = Modifier.fillMaxWidth()) { Text("Erlauben") }
                            if (isSamsung) Text("Samsung: zusätzlich Einstellungen → Akku → Hintergrund-Nutzungslimits → diese App NICHT in „Apps im Standby“.",
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = ::next) { Text("Später") }
                        }
                    }

                    OnboardingStep.OVERLAY -> Page(Icons.Filled.Fullscreen, "Ganzen Bildschirm abdecken",
                        "Damit die gesperrte App auch hinter der Navigationsleiste unten nicht durchscheint, " +
                            "braucht die App die Erlaubnis „Über anderen Apps einblenden“. Optional – ohne sie funktioniert die Sperre trotzdem.") {
                        if (ovl) Done("Erledigt") else {
                            Button(onClick = { open(ctx, Permissions.overlaySettings(ctx)) }, modifier = Modifier.fillMaxWidth()) { Text("Erlauben") }
                            Text("Dort: NFC Focus → „Über anderen Apps einblenden“ einschalten.", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = ::next) { Text("Später") }
                        }
                    }

                    OnboardingStep.NFC -> Page(Icons.Filled.Nfc, "NFC einschalten", "Damit dein Handy den Tag lesen kann, muss NFC an sein.") {
                        if (!Permissions.nfcAvailable(ctx)) Text("Dieses Gerät hat leider kein NFC. Sperren per Timer und Zeitplan funktionieren trotzdem.",
                            color = MaterialTheme.colorScheme.error)
                        if (nfc) Done("NFC ist an") else {
                            Button(onClick = { open(ctx, Permissions.nfcSettings()) }, modifier = Modifier.fillMaxWidth()) { Text("NFC-Einstellungen öffnen") }
                            TextButton(onClick = ::next) { Text("Später") }
                        }
                    }

                    OnboardingStep.APPS -> {
                        Text("Welche Apps lenken dich ab?", style = MaterialTheme.typography.headlineSmall)
                        Text("Tippe sie an. Du kannst das später jederzeit ändern.", style = MaterialTheme.typography.bodyMedium)
                    }

                    OnboardingStep.TAG -> Page(Icons.Filled.Nfc, "Tag koppeln",
                        "Halte deinen Tag an die Rückseite deines Handys" + (if (isSamsung) " (etwa in der Mitte)." else ".") +
                            "\n\nDanach: Einmal antippen = sperren, nochmal antippen = entsperren.") {
                        when {
                            state.tags.isNotEmpty() -> Done("Tag gekoppelt")
                            pairing != null -> Text("Halte jetzt den Tag ans Handy …", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleMedium)
                            else -> Button(onClick = { app.tags.startPairing(PairingRequest(state.profiles.first().id, "Mein Tag")) },
                                modifier = Modifier.fillMaxWidth().testTag("ob_pair")) { Text("Tag jetzt koppeln") }
                        }
                        TextButton(onClick = { app.tags.cancelPairing(); next() }) { Text("Noch keinen Tag – später") }
                    }

                    OnboardingStep.DONE -> Page(Icons.Filled.CheckCircle, "Fertig!",
                        if (state.tags.isNotEmpty()) "Tipp deinen Tag an, um deine Apps zu sperren. Zum Entsperren nochmal antippen."
                        else "Sobald du einen Tag hast, koppelst du ihn auf der Startseite. Bis dahin kannst du per Timer oder Zeitplan sperren.") {
                        Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth().testTag("ob_finish")) { Text("Zur App") }
                    }
                }
            }
            if (current == OnboardingStep.APPS) Box(Modifier.padding(top = 64.dp)) { AppsScreen(Modifier, embedded = true) }
        }
        // Navigation
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            if (step > 0 && current != OnboardingStep.DONE) TextButton(onClick = { step-- }) { Text("Zurück") } else Spacer(Modifier)
            val canNext = when (current) {
                OnboardingStep.WELCOME, OnboardingStep.DONE -> false
                OnboardingStep.ACCESSIBILITY -> acc
                OnboardingStep.APPS -> hasApps
                else -> true
            }
            if (current != OnboardingStep.WELCOME && current != OnboardingStep.DONE) {
                OutlinedButton(onClick = ::next, enabled = canNext, modifier = Modifier.testTag("ob_next")) { Text("Weiter") }
            }
        }
    }
}

@Composable
private fun Page(icon: ImageVector, title: String, text: String, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(24.dp))
        Box(Modifier.size(88.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        content()
    }
}

@Composable
private fun Done(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

private fun open(ctx: Context, i: Intent) = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
