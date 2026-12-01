package app.nfcfocus.block

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.nfcfocus.core.Decision
import app.nfcfocus.core.LockReason
import app.nfcfocus.ui.formatTime
import kotlinx.coroutines.delay

fun reasonText(b: Decision.Block?): String = when (b?.reason) {
    LockReason.TAG -> "Gesperrt per Tag – bis du ihn wieder scannst."
    LockReason.TIMER -> "Timer-Sperre bis ${formatTime(b.until)}."
    LockReason.SCHEDULE -> "Zeitplan aktiv bis ${formatTime(b.until)}."
    LockReason.DAILY_LIMIT -> "Tageslimit erreicht – wieder frei ab Mitternacht."
    null -> ""
}

/** Was der Nutzer tun kann – nur Tag erwähnen, wenn einer gekoppelt ist. */
fun unlockHint(b: Decision.Block?, hasTag: Boolean): String = when {
    hasTag -> "Halte deinen Tag ans Handy, um zu entsperren."
    b?.reason == LockReason.TIMER || b?.reason == LockReason.SCHEDULE -> "Endet automatisch um ${formatTime(b.until)}."
    b?.reason == LockReason.DAILY_LIMIT -> "Morgen ist die App wieder frei."
    else -> "Koppel einen Tag in der App, um künftig per Tag zu entsperren."
}

/**
 * Sperrbildschirm. Notfall-Bestätigung inline (kein Dialog-Fenster – das Overlay hat keine Activity).
 */
@Composable
fun BlockContent(
    appLabel: String,
    block: Decision.Block?,
    emergencyRemaining: Int,
    hasTag: Boolean,
    onHome: () -> Unit,
    onEmergency: () -> String?, // null = erfolgreich, sonst Fehlermeldung
) {
    var confirm by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.Lock, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text("$appLabel ist gesperrt", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(reasonText(block), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(unlockHint(block, hasTag), textAlign = TextAlign.Center)
            info?.let { Spacer(Modifier.height(12.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(32.dp))
            if (!confirm) {
                Button(onClick = onHome, modifier = Modifier.fillMaxWidth()) { Text("Zum Startbildschirm") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { confirm = true }, enabled = emergencyRemaining > 0, modifier = Modifier.fillMaxWidth()) {
                    Text("Notfall-Entsperrung ($emergencyRemaining übrig)")
                }
            } else {
                Text("Alle Sperren aufheben? Das verbraucht 1 von $emergencyRemaining Notfall-Entsperrungen diesen Monat.",
                    textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { info = onEmergency(); confirm = false }, modifier = Modifier.fillMaxWidth()) { Text("Ja, entsperren") }
                TextButton(onClick = { confirm = false }) { Text("Abbrechen") }
            }
        }
    }
}

@Composable
fun PauseContent(appLabel: String, seconds: Int, onCancel: () -> Unit, onOpen: () -> Unit) {
    var left by remember { mutableIntStateOf(seconds) }
    LaunchedEffect(Unit) { while (left > 0) { delay(1000); left-- } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.SelfImprovement, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text("Einatmen … ausatmen.", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text("Willst du $appLabel jetzt wirklich öffnen?", textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            Button(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Nein, lieber nicht") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpen, enabled = left == 0, modifier = Modifier.fillMaxWidth()) {
                Text(if (left > 0) "Öffnen ($left s)" else "Trotzdem öffnen")
            }
        }
    }
}
