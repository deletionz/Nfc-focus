package app.nfcfocus.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Neutrales Branding – zentral austauschbar
private val Brand = Color(0xFF7FD1C0)
private val Dark = darkColorScheme(primary = Brand, secondary = Color(0xFFB0CCC6))
private val Light = lightColorScheme(primary = Color(0xFF006B5E), secondary = Color(0xFF4A635E))

@Composable
fun FocusTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val dateTimeFmt = DateTimeFormatter.ofPattern("dd.MM. HH:mm")

fun formatTime(epochMs: Long?, now: Long = System.currentTimeMillis()): String {
    if (epochMs == null) return "–"
    val zone = ZoneId.systemDefault()
    val t = Instant.ofEpochMilli(epochMs).atZone(zone)
    val sameDay = t.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return t.format(if (sameDay) timeFmt else dateTimeFmt)
}

fun formatMinuteOfDay(m: Int) = "%02d:%02d".format(m / 60, m % 60)
