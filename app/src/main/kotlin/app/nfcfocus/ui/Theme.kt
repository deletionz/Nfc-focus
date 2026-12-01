package app.nfcfocus.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Design: ruhig & minimal, immer dunkel. Naturtöne – Salbei (Fokus), Sand (Wärme), weiches Koralle (Hinweise).
 * Zentral austauschbar fürs spätere Branding.
 */
object Palette {
    val Background = Color(0xFF111412)
    val Surface = Color(0xFF111412)
    val Container = Color(0xFF1A1F1C)
    val ContainerHigh = Color(0xFF222823)
    val ContainerHighest = Color(0xFF2B322D)
    val Outline = Color(0xFF3A433D)
    val OutlineSoft = Color(0xFF2A302C)

    val Sage = Color(0xFFA3BFA6)
    val SageDeep = Color(0xFF2F4535)
    val OnSage = Color(0xFF0F1D14)
    val Sand = Color(0xFFD9C8A9)
    val SandDeep = Color(0xFF3F3727)
    val Clay = Color(0xFFCFA48E)
    val Coral = Color(0xFFE5A093)
    val CoralDeep = Color(0xFF4A2A24)

    val Text = Color(0xFFE7EAE5)
    val TextMuted = Color(0xFFA2ABA4)
}

private val Colors = darkColorScheme(
    primary = Palette.Sage, onPrimary = Palette.OnSage,
    primaryContainer = Palette.SageDeep, onPrimaryContainer = Color(0xFFCFE3D1),
    secondary = Palette.Sand, onSecondary = Color(0xFF2A2418),
    secondaryContainer = Palette.ContainerHigh, onSecondaryContainer = Palette.Text,
    tertiary = Palette.Clay, onTertiary = Color(0xFF2E1D14),
    tertiaryContainer = Palette.SandDeep, onTertiaryContainer = Color(0xFFF0E3CC),
    error = Palette.Coral, onError = Color(0xFF3A1610),
    errorContainer = Palette.CoralDeep, onErrorContainer = Color(0xFFF6D6CF),
    background = Palette.Background, onBackground = Palette.Text,
    surface = Palette.Surface, onSurface = Palette.Text,
    surfaceVariant = Palette.ContainerHigh, onSurfaceVariant = Palette.TextMuted,
    surfaceContainerLowest = Palette.Background, surfaceContainerLow = Palette.Container,
    surfaceContainer = Palette.Container, surfaceContainerHigh = Palette.ContainerHigh,
    surfaceContainerHighest = Palette.ContainerHighest,
    outline = Palette.Outline, outlineVariant = Palette.OutlineSoft,
)

private val Type = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Light, letterSpacing = (-0.5).sp),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Light),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Light, letterSpacing = (-0.25).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Normal),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Normal),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
        bodyLarge = t.bodyLarge.copy(lineHeight = 24.sp),
        bodyMedium = t.bodyMedium.copy(lineHeight = 21.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    )
}

private val Shape = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun FocusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, shapes = Shape, content = content)
}

/** Kleine Überschrift über Abschnitten (Großbuchstaben, gesperrt). */
val SectionLabel = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.4.sp, color = Palette.TextMuted)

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

/** "1 h 20 min" / "45 min" */
fun formatDuration(ms: Long): String {
    val min = ms / 60_000
    return if (min >= 60) "%d:%02d h".format(min / 60, min % 60) else "$min min"
}
