package app.nfcfocus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Fokuszeit der letzten 7 Tage als ruhige Balkenreihe; heute hervorgehoben. */
@Composable
fun WeekChart(days: List<Pair<LocalDate, Long>>, modifier: Modifier = Modifier) {
    val total = days.sumOf { it.second }
    val max = days.maxOfOrNull { it.second }?.coerceAtLeast(30 * 60_000L) ?: 1L // min. Skala 30 min
    Card(modifier.fillMaxWidth().testTag("week_chart"), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("LETZTE 7 TAGE", style = SectionLabel, modifier = Modifier.weight(1f))
                Text(if (total > 0) formatDuration(total) else "–", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom) {
                days.forEachIndexed { i, (_, ms) ->
                    val today = i == days.lastIndex
                    val frac = (ms.toFloat() / max).coerceIn(0f, 1f)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier.width(18.dp).height(if (ms > 0) (6 + 90 * frac).dp else 4.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when {
                                        ms == 0L -> MaterialTheme.colorScheme.outlineVariant
                                        today -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    }
                                ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                days.forEachIndexed { i, (d, _) ->
                    Text(
                        d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.GERMAN).take(2),
                        Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (i == days.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
