package app.nfcfocus.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.nfcfocus.core.EngineState
import app.nfcfocus.core.Profile

/** Profilauswahl – nur sichtbar, wenn "Mehrere Profile" aktiv ist. Liefert das gewählte Profil. */
@Composable
fun rememberProfileSelection(state: EngineState): Pair<Profile, @Composable () -> Unit> {
    var selected by rememberSaveable { mutableStateOf(state.profiles.first().id) }
    val profile = state.profile(selected) ?: state.profiles.first()
    val picker: @Composable () -> Unit = {
        if (state.settings.features.multipleProfiles && state.profiles.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.profiles.forEach { p -> FilterChip(selected = p.id == profile.id, onClick = { selected = p.id }, label = { Text(p.name) }) }
            }
        }
    }
    return profile to picker
}

/** Zeigt Fehlermeldungen aus Engine-Effekten. */
class ErrorHolder { var text by mutableStateOf<String?>(null) }

@Composable
fun rememberErrors() = remember { ErrorHolder() }

@Composable
fun ErrorDialog(h: ErrorHolder) {
    h.text?.let { m ->
        AlertDialog(onDismissRequest = { h.text = null }, confirmButton = { TextButton({ h.text = null }) { Text("OK") } }, text = { Text(m) })
    }
}

fun ErrorHolder.from(out: app.nfcfocus.core.Outcome) {
    out.effects.filterIsInstance<app.nfcfocus.core.Effect.Error>().firstOrNull()?.let { text = it.message }
}
