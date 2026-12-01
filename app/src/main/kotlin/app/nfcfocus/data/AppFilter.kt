package app.nfcfocus.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Was darf überhaupt gesperrt werden? Wichtig für den Minimal-Modus ("alles außer …"):
 * Startbildschirm, Telefon/Notruf, Einstellungen, eigene App und Systemkomponenten ohne App-Icon nie.
 */
class AppFilter(private val ctx: Context) {
    private val pm = ctx.packageManager
    private val cache = HashMap<String, Boolean>()

    private fun homePackage(): String? = runCatching {
        pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }.getOrNull()

    fun isBlockable(pkg: String): Boolean {
        if (pkg.startsWith(OWN_PREFIX)) return false
        if (pkg in AppCatalog.NEVER_BLOCK) return false
        if (pkg == homePackage()) return false
        // Nur echte Apps (mit Icon im App-Drawer) – System-Dialoge, Installer, Berechtigungsdialoge nie
        return cache.getOrPut(pkg) { pm.getLaunchIntentForPackage(pkg) != null }
    }

    companion object { const val OWN_PREFIX = "app.nfcfocus" }
}
