package app.nfcfocus.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ergebnis eines Tag-Scans, das gefeiert wird. */
sealed interface Celebration {
    data object Locked : Celebration
    data class Unlocked(val focusedMs: Long?) : Celebration
}

/**
 * Kurzer Vollbild-Moment nach dem Tag-Scan: Symbol federt herein, Wellen breiten sich aus (wie NFC).
 * Schließt sich nach [durationMs] selbst oder per Tipp.
 */
@Composable
fun ScanCelebration(c: Celebration, onDone: () -> Unit, durationMs: Long = 1900) {
    val scale = remember { Animatable(0.6f) }
    val wave = remember { Animatable(0f) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(c) {
        launch { fade.animateTo(1f, tween(180)) }
        launch { scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)) }
        launch { wave.animateTo(1f, tween(1400, easing = LinearOutSlowInEasing)) }
        delay(durationMs)
        fade.animateTo(0f, tween(220))
        onDone()
    }
    val locked = c is Celebration.Locked
    val accent = if (locked) MaterialTheme.colorScheme.primary else Palette.Sand
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f * fade.value))
            .clickable(remember { MutableInteractionSource() }, indication = null) { onDone() }
            .testTag("celebration"),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp).scale(0.98f + 0.02f * fade.value)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(240.dp)) {
                // NFC-artige Wellen
                Canvas(Modifier.size(240.dp)) {
                    val maxR = size.minDimension / 2
                    for (i in 0..2) {
                        val p = ((wave.value - i * 0.18f) / (1f - i * 0.18f)).coerceIn(0f, 1f)
                        if (p <= 0f) continue
                        drawCircle(accent.copy(alpha = (1f - p) * 0.9f * fade.value), radius = maxR * (0.4f + 0.6f * p),
                            style = Stroke(width = 3.dp.toPx()))
                    }
                }
                Box(Modifier.size(112.dp).scale(scale.value).clip(CircleShape)
                    .background(if (locked) MaterialTheme.colorScheme.primaryContainer else Palette.SandDeep),
                    contentAlignment = Alignment.Center) {
                    Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, null, Modifier.size(48.dp), tint = accent)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(if (locked) "Fokus aktiv" else "Willkommen zurück", style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = fade.value))
            Spacer(Modifier.height(8.dp))
            Text(
                when (c) {
                    Celebration.Locked -> "Tipp den Tag erneut, um zu entsperren."
                    is Celebration.Unlocked -> c.focusedMs?.takeIf { it >= 60_000 }?.let { "${formatDuration(it)} fokussiert. Stark." }
                        ?: "Schön, dass du da bist."
                },
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = fade.value),
            )
        }
    }
}

fun app.nfcfocus.nfc.ScanResult.toCelebration(): Celebration? = when (this) {
    is app.nfcfocus.nfc.ScanResult.Locked -> Celebration.Locked
    is app.nfcfocus.nfc.ScanResult.Unlocked -> Celebration.Unlocked(focusedMs)
    else -> null
}
