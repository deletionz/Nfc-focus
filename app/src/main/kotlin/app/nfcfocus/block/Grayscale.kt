package app.nfcfocus.block

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

/** Schnittstelle zu den System-Einstellungen (für Tests austauschbar). */
interface SecureSettings {
    fun getInt(key: String, def: Int): Int
    fun putInt(key: String, value: Int): Boolean
}

class AndroidSecureSettings(private val ctx: Context) : SecureSettings {
    override fun getInt(key: String, def: Int) = Settings.Secure.getInt(ctx.contentResolver, key, def)
    override fun putInt(key: String, value: Int) = runCatching { Settings.Secure.putInt(ctx.contentResolver, key, value) }.getOrDefault(false)
}

/**
 * Schaltet das Display während einer Sperre auf Graustufen (Android-Farbkorrektur "Monochrom").
 * Merkt sich den vorherigen Zustand und stellt ihn exakt wieder her – auch wenn der Nutzer
 * Graustufen schon vorher selbst aktiv hatte.
 */
class GrayscaleController(private val settings: SecureSettings, private val prefs: SharedPreferences) {
    /** true, wenn WIR Graustufen eingeschaltet haben (nur dann schalten wir sie auch wieder aus). */
    private var ownedByUs: Boolean
        get() = prefs.getBoolean(KEY_OWNED, false)
        set(v) { prefs.edit().putBoolean(KEY_OWNED, v).apply() }

    fun apply(shouldBeGray: Boolean) {
        val enabled = settings.getInt(ENABLED, 0) == 1 && settings.getInt(MODE, -1) == MONOCHROME
        when {
            shouldBeGray && !enabled -> {
                prefs.edit().putInt(KEY_PREV_ENABLED, settings.getInt(ENABLED, 0))
                    .putInt(KEY_PREV_MODE, settings.getInt(MODE, -1)).apply()
                if (settings.putInt(MODE, MONOCHROME) && settings.putInt(ENABLED, 1)) ownedByUs = true
                else Log.w(TAG, "Graustufen nicht setzbar (WRITE_SECURE_SETTINGS fehlt?)")
            }
            !shouldBeGray && enabled && ownedByUs -> {
                settings.putInt(MODE, prefs.getInt(KEY_PREV_MODE, -1).takeIf { it >= 0 } ?: MONOCHROME)
                settings.putInt(ENABLED, prefs.getInt(KEY_PREV_ENABLED, 0))
                ownedByUs = false
            }
            !shouldBeGray && !enabled -> ownedByUs = false
        }
    }

    companion object {
        private const val TAG = "Grayscale"
        const val ENABLED = "accessibility_display_daltonizer_enabled"
        const val MODE = "accessibility_display_daltonizer"
        const val MONOCHROME = 0
        private const val KEY_OWNED = "owned"
        private const val KEY_PREV_ENABLED = "prev_enabled"
        private const val KEY_PREV_MODE = "prev_mode"

        fun hasPermission(ctx: Context) =
            ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        fun adbCommand(ctx: Context) = "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS"
    }
}
