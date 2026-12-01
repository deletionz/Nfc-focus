package app.nfcfocus.admin

import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.nfcfocus.BuildConfig
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.core.toHex
import app.nfcfocus.nfc.Feedback
import app.nfcfocus.nfc.ScanResult
import app.nfcfocus.ui.FocusTheme

class AdminActivity : ComponentActivity() {
    private lateinit var vault: KeyVault
    private lateinit var controller: AdminController
    private var settings by mutableStateOf(AdminSettings(aar = DEFAULT_AAR, lock = true))
    private var hasKey by mutableStateOf(false)
    private val log = mutableStateListOf<LogEntry>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vault = KeyVault(getSharedPreferences("admin_vault", MODE_PRIVATE), AndroidKeystoreWrapper())
        controller = AdminController.create(filesDir, vault, BuildConfig.TAG_PUBLIC_KEY.hexToBytes())
        hasKey = vault.hasKey()
        setContent { FocusTheme { Screen() } }
    }

    override fun onResume() {
        super.onResume()
        NfcAdapter.getDefaultAdapter(this)?.enableReaderMode(this, { tag ->
            val entry = try { NfcANtagIo(tag).use { controller.handle(it, settings) } }
            catch (e: Exception) { LogEntry(false, e.message ?: "Fehler") }
            Feedback.of(this, if (entry.ok) ScanResult.Paired(entry.text) else ScanResult.Rejected(entry.text))
            runOnUiThread { log.add(0, entry); if (log.size > 50) log.removeAt(log.lastIndex) }
        }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
    }

    override fun onPause() {
        runCatching { NfcAdapter.getDefaultAdapter(this)?.disableReaderMode(this) }
        super.onPause()
    }

    private fun importKey(uri: Uri) {
        val entry = try {
            val text = contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: error("Datei leer")
            vault.store(KeyVault.parseKeyFile(text))
            hasKey = true
            LogEntry(true, "Schlüssel importiert. Lösche die Datei jetzt vom Handy!")
        } catch (e: Exception) { LogEntry(false, "Import fehlgeschlagen: ${e.message}") }
        log.add(0, entry)
    }

    private fun shareLedger() {
        val f = controller.ledger.file
        if (!f.exists()) { log.add(0, LogEntry(false, "Noch keine Tags beschrieben")); return }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Ledger teilen"))
    }

    @Composable
    private fun Screen() {
        var confirmDelete by remember { mutableStateOf(false) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::importKey) }
        Scaffold { pad ->
            LazyColumn(
                Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp).testTag("admin"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Spacer(Modifier.padding(top = 4.dp)); Text("Tag-Writer", style = MaterialTheme.typography.headlineMedium) }
                item {
                    // Status zuerst: sofort sichtbar, auch auf kleinen Displays
                    Card(Modifier.fillMaxWidth()) {
                        Text(
                            if (settings.mode == Mode.WRITE && !hasKey) "Erst Schlüssel importieren"
                            else "Bereit – Tag an die Handy-Rückseite halten",
                            Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                item { KeyCard(onImport = { picker.launch(arrayOf("*/*")) }, onDelete = { confirmDelete = true }) }
                item { SettingsBlock() }
                if (log.isNotEmpty()) item { Text("Verlauf", style = MaterialTheme.typography.titleMedium) }
                items(log) { e ->
                    Text((if (e.ok) "✓ " else "✗ ") + e.text,
                        color = if (e.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                }
                item { OutlinedButton(onClick = ::shareLedger) { Text("Ledger (CSV) teilen") } }
                item { Spacer(Modifier.padding(bottom = 16.dp)) }
            }
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Schlüssel entfernen?") },
            text = { Text("Ohne Backup der .privkey-Datei kannst du keine neuen Original-Tags mehr erstellen.") },
            confirmButton = { TextButton({ vault.delete(); hasKey = false; confirmDelete = false }) { Text("Entfernen") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Abbrechen") } },
        )
    }

    @Composable
    private fun KeyCard(onImport: () -> Unit, onDelete: () -> Unit) {
        val match = if (hasKey) controller.keyMatchesApp() else null
        Card(colors = CardDefaults.cardColors(containerColor =
            if (!hasKey || match == false) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp).fillMaxWidth()) {
                Text("Schlüssel", style = MaterialTheme.typography.titleMedium)
                if (!hasKey) {
                    Text("Importiere deine .privkey-Datei (vom PC aufs Handy kopieren, danach dort löschen).")
                    Button(onClick = onImport, modifier = Modifier.testTag("import")) { Text("Schlüssel importieren") }
                } else {
                    val pub = vault.publicKey()?.toHex() ?: "?"
                    Text("Public Key: ${pub.take(8)}…${pub.takeLast(8)}", style = MaterialTheme.typography.bodySmall)
                    Text(when (match) {
                        true -> if (BuildConfig.DEBUG) "✓ Passt zur Debug-App (DEV-Schlüssel – nur zum Testen!)" else "✓ Passt zu dieser App-Version"
                        else -> "⚠ Passt NICHT zum Public Key dieser App – Tags werden abgelehnt"
                    })
                    TextButton(onClick = onDelete) { Text("Schlüssel entfernen") }
                }
            }
        }
    }

    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    @Composable
    private fun SettingsBlock() {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(settings.mode == Mode.WRITE, { settings = settings.copy(mode = Mode.WRITE) }, { Text("Schreiben") })
                FilterChip(settings.mode == Mode.VERIFY, { settings = settings.copy(mode = Mode.VERIFY) }, { Text("Nur prüfen") })
            }
            if (settings.mode == Mode.WRITE) {
                Text("Öffnet beim Scannen:", style = MaterialTheme.typography.labelLarge)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("app.nfcfocus" to "Kunden-App", "app.nfcfocus.debug" to "Debug-App", null to "Nichts").forEach { (pkg, label) ->
                        FilterChip(settings.aar == pkg, { settings = settings.copy(aar = pkg) }, { Text(label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Schreibschutz")
                        Text("Nur mit deinem Schlüssel neu beschreibbar", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(settings.lock, { settings = settings.copy(lock = it) })
                }
                Text("Nächste Seriennummer: #${controller.ledger.nextSerial()}  ·  bisher ${controller.ledger.entries().size} Tags",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    companion object {
        val DEFAULT_AAR = if (BuildConfig.DEBUG) "app.nfcfocus.debug" else "app.nfcfocus"
    }
}
