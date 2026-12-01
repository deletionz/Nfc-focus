package app.nfcfocus.data

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

data class AppEntry(val pkg: String, val label: String, val icon: Drawable?)

object AppCatalog {
    /** Pakete, die nie sperrbar sein sollen (Notruf/Telefon). */
    private val NEVER_BLOCK = setOf(
        "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.phone", "com.android.emergency", "com.android.settings",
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
