package app.nfcfocus.data

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

data class AppEntry(val pkg: String, val label: String, val icon: Drawable?)

object AppCatalog {
    /** Pakete, die nie sperrbar sein sollen (Notruf/Telefon). */
    val NEVER_BLOCK = setOf(
        "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
        "com.samsung.android.app.telephonyui", "com.android.server.telecom",
        "com.android.phone", "com.android.emergency", "com.sec.android.app.safetyassurance",
        "com.android.settings", "com.android.systemui",
    )

    /** Vorschläge für den Minimal-Modus (sofern installiert). */
    val MINIMAL_SUGGESTIONS = setOf(
        // Nachrichten
        "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.whatsapp", "org.thoughtcrime.securesms", "org.telegram.messenger",
        // Navigation
        "com.google.android.apps.maps", "com.waze",
        // Kamera, Uhr, Rechner, Kalender
        "com.sec.android.app.camera", "com.google.android.GoogleCamera", "com.sec.android.app.clockpackage", "com.google.android.deskclock",
        "com.sec.android.app.popupcalculator", "com.google.android.calculator", "com.samsung.android.calendar", "com.google.android.calendar",
        // Musik, ÖPNV
        "com.spotify.music", "de.hafas.android.db", "de.db.dbnavigator",
    )

    fun launcherApps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it }
            .distinctBy { it.first }
            .filter { (pkg, _) -> pkg !in NEVER_BLOCK && !pkg.startsWith(ctx.packageName.substringBefore(".debug")) }
            .map { (pkg, ri) -> AppEntry(pkg, ri.loadLabel(pm).toString(), runCatching { ri.loadIcon(pm) }.getOrNull()) }
            .sortedBy { it.label.lowercase() }
    }
}
