package app.nfcfocus.block

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SelfImprovement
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.nfcfocus.core.Decision
import app.nfcfocus.core.LockReason
import app.nfcfocus.ui.Palette
import app.nfcfocus.ui.formatDuration
import app.nfcfocus.ui.formatTime
import kotlinx.coroutines.delay

fun reasonText(b: Decision.Block?): String = when (b?.reason) {
    LockReason.TAG -> "Gesperrt per Tag."
    LockReason.TIMER -> "Timer bis ${formatTime(b.until)}."
    LockReason.SCHEDULE -> "Zeitplan bis ${formatTime(b.until)}."
    LockReason.DAILY_LIMIT -> "Tageslimit für heute erreicht."
    null -> ""
}

/** Was der Nutzer tun kann – nur Tag erwähnen, wenn einer gekoppelt ist. */
fun unlockHint(b: Decision.Block?, hasTag: Boolean): String = when {
    hasTag -> "Halte deinen Tag ans Handy, um zu entsperren."
    b?.reason == LockReason.TIMER || b?.reason == LockReason.SCHEDULE -> "Endet automatisch um ${formatTime(b.until)}."
    b?.reason == LockReason.DAILY_LIMIT -> "Morgen ist die App wieder frei."
    else -> "Koppel einen Tag in der App, um künftig per Tag zu entsperren."
}

/** Ruhige, motivierende Sätze – Lob statt Verbot. */
val QUOTES = listOf(
    "Du hast gerade Zeit zurückgewonnen.",
    "Das Wichtigste passiert gerade nicht auf dem Bildschirm.",
    "Langeweile ist der Anfang guter Ideen.",
    "Fünf Minuten nichts tun ist auch etwas.",
    "Dein Fokus gehört dir.",
    "Was wolltest du eigentlich gerade machen?",
    "Kein Feed ist so spannend wie dein Leben.",
    "Ein Atemzug statt ein Scroll.",
    "Der Moment ist jetzt – nicht im Feed.",
    "Stark. Du bleibst dran.",
    "Später ist auch noch Zeit.",
    "Weniger Bildschirm, mehr Welt.",
)

/** Stabil je App + Tag, damit der Spruch nicht bei jedem Öffnen springt. */
fun quoteFor(pkg: String, dayKey: String): String = QUOTES[Math.floorMod((pkg + dayKey).hashCode(), QUOTES.size)]

data class FocusStats(val focusToday: Long, val streak: Int, val blockedToday: Int)

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun StatRow(stats: FocusStats) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 18.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Stat(formatDuration(stats.focusToday), "Fokus heute", Modifier.weight(1f))
        Stat("${stats.streak}", if (stats.streak == 1) "Tag Streak" else "Tage Streak", Modifier.weight(1f))
        Stat("${stats.blockedToday}", "abgewehrt", Modifier.weight(1f))
    }
}

/**
 * Sperrbildschirm: ruhig und motivierend. Notfall-Bestätigung inline (Overlay hat kein Dialog-Fenster).
 */
@Composable
fun BlockContent(
    appLabel: String,
    block: Decision.Block?,
    emergencyRemaining: Int,
    hasTag: Boolean,
    periodText: String = "diese Woche",
    stats: FocusStats,
    quote: String,
    onHome: () -> Unit,
    onEmergency: () -> String?, // null = erfolgreich, sonst Fehlermeldung
) {
    var confirm by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxSize().testTag("block_screen"), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(28.dp))
            Text("$appLabel macht gerade Pause", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text("„$quote“", style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                color = Palette.Sand, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            StatRow(stats)
            Spacer(Modifier.height(20.dp))
            Text("${reasonText(block)} ${unlockHint(block, hasTag)}", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            info?.let { Spacer(Modifier.height(12.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            if (!confirm) {
                Button(onClick = onHome, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Zurück zum Startbildschirm") }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { confirm = true }, enabled = emergencyRemaining > 0) {
                    Text("Notfall-Entsperrung ($emergencyRemaining übrig)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Text("Alle Sperren aufheben? Das verbraucht 1 von $emergencyRemaining Notfall-Entsperrungen $periodText.",
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { info = onEmergency(); confirm = false }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("Ja, entsperren")
                }
                TextButton(onClick = { confirm = false }) { Text("Lieber nicht") }
            }
        }
    }
}

@Composable
fun PauseContent(appLabel: String, seconds: Int, onCancel: () -> Unit, onOpen: () -> Unit) {
    var left by remember { mutableIntStateOf(seconds) }
    LaunchedEffect(Unit) { while (left > 0) { delay(1000); left-- } }
    // Atem-Rhythmus: 4 s ein, 4 s aus
    val inhale = (seconds - left) % 8 < 4
    Surface(Modifier.fillMaxSize().testTag("pause_screen"), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            val size by androidx.compose.animation.core.animateDpAsState(
                if (inhale) 132.dp else 92.dp, androidx.compose.animation.core.tween(3800), label = "atmen")
            Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.SelfImprovement, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(28.dp))
            Text(if (inhale) "Einatmen …" else "Ausatmen …", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text("Willst du $appLabel jetzt wirklich öffnen?", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Button(onClick = onCancel, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Nein, lieber nicht") }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onOpen, enabled = left == 0) {
                Text(if (left > 0) "Öffnen in $left s" else "Trotzdem öffnen", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
