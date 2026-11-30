package app.nfcfocus.block

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import app.nfcfocus.core.Effect
import app.nfcfocus.core.Event
import app.nfcfocus.core.LockReason
import app.nfcfocus.focusApp
import app.nfcfocus.nfc.NfcReader
import app.nfcfocus.nfc.ScanResult
import app.nfcfocus.ui.FocusTheme
import app.nfcfocus.ui.formatTime
import kotlinx.coroutines.delay

class BlockActivity : ComponentActivity() {
    private lateinit var reader: NfcReader

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reader = NfcReader(this) { r -> if (r is ScanResult.Unlocked) recheckOrFinish() }
        render(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render(intent)
    }

    override fun onResume() { super.onResume(); reader.enable() }
    override fun onPause() { reader.disable(); super.onPause() }

    private fun render(i: Intent) {
        val pkg = i.getStringExtra(EXTRA_PKG) ?: return finish()
        val mode = i.getStringExtra(EXTRA_MODE)
        setContent {
            FocusTheme {
                BackHandler { goHome() }
                if (mode == MODE_PAUSE) PauseScreen(pkg, i.getIntExtra(EXTRA_SECONDS, 10))
                else BlockScreen(pkg)
            }
        }
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    @Composable
    private fun BlockScreen(pkg: String) {
        val repo = focusApp.repo
        val state by repo.state.collectAsState()
        val decision = remember(state) { repo.decide(pkg) }
        LaunchedEffect(decision) { if (decision !is Decision.Block) finish() }
        val block = decision as? Decision.Block
        val remaining = repo.engine.emergencyRemaining(state, repo.now())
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
                Text("${appLabel(pkg)} ist gesperrt", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(reasonText(block), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text("Halte deinen Tag ans Handy, um zu entsperren.", textAlign = TextAlign.Center)
                info?.let { Spacer(Modifier.height(12.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(32.dp))
                Button(onClick = ::goHome, modifier = Modifier.fillMaxWidth()) { Text("Zum Startbildschirm") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { confirm = true }, enabled = remaining > 0, modifier = Modifier.fillMaxWidth()) {
                    Text("Notfall-Entsperrung ($remaining übrig)")
                }
            }
        }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Notfall-Entsperrung?") },
            text = { Text("Das hebt alle aktiven Sperren auf und verbraucht 1 von $remaining Notfall-Entsperrungen diesen Monat.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val out = repo.dispatch(Event.EmergencyUnlock)
                    if (out.effects.any { it is Effect.Unlocked }) recheckOrFinish()
                    else info = "Keine Notfall-Entsperrungen mehr übrig."
                }) { Text("Entsperren") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } },
        )
    }

    @Composable
    private fun PauseScreen(pkg: String, seconds: Int) {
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
                Text("Willst du ${appLabel(pkg)} jetzt wirklich öffnen?", textAlign = TextAlign.Center)
                Spacer(Modifier.height(32.dp))
                Button(onClick = ::goHome, modifier = Modifier.fillMaxWidth()) { Text("Nein, lieber nicht") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        focusApp.repo.dispatch(Event.PausePassed(pkg))
                        packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                        finish()
                    },
                    enabled = left == 0,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (left > 0) "Öffnen ($left s)" else "Trotzdem öffnen") }
            }
        }
    }

    private fun reasonText(b: Decision.Block?): String = when (b?.reason) {
        LockReason.TAG -> "Gesperrt per Tag – bis du ihn wieder scannst."
        LockReason.TIMER -> "Timer-Sperre bis ${formatTime(b.until)}."
        LockReason.SCHEDULE -> "Zeitplan aktiv bis ${formatTime(b.until)}."
        LockReason.DAILY_LIMIT -> "Tageslimit erreicht – wieder frei ab Mitternacht."
        null -> ""
    }

    private fun recheckOrFinish() {
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: return finish()
        if (focusApp.repo.decide(pkg) !is Decision.Block) finish()
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_SECONDS = "seconds"
        private const val MODE_PAUSE = "pause"

        fun intent(ctx: Context, pkg: String, d: Decision): Intent =
            Intent(ctx, BlockActivity::class.java).putExtra(EXTRA_PKG, pkg).apply {
                if (d is Decision.Pause) putExtra(EXTRA_MODE, MODE_PAUSE).putExtra(EXTRA_SECONDS, d.seconds)
            }
    }
}
