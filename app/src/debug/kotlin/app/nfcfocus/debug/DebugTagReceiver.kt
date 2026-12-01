package app.nfcfocus.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.nfcfocus.core.Event
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.focusApp
import app.nfcfocus.nfc.PairingRequest

/**
 * NUR DEBUG-BUILD – Testhaken für E2E-Tests per adb (existiert im Release nicht).
 *
 * Tag-Scan (gleicher Codepfad wie echtes NFC):
 *   adb shell am broadcast -n app.nfcfocus.debug/app.nfcfocus.debug.DebugTagReceiver --es uid 04AA.. --es payload <hex> [--es pair Name]
 * Weitere Befehle (--es cmd ...):
 *   block --es pkg <paket>   App zur Sperrliste hinzufügen
 *   state                     Kurzstatus zurückgeben
 */
class DebugTagReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.focusApp
        val result = when (intent.getStringExtra("cmd")) {
            "block" -> {
                val pkg = intent.getStringExtra("pkg") ?: return
                val p = app.repo.state.value.profiles.first()
                app.repo.dispatch(Event.UpsertProfile(p.copy(blockedPackages = p.blockedPackages + pkg))).effects.toString()
            }
            "state" -> {
                val s = app.repo.state.value
                val now = app.repo.now()
                s.profiles.joinToString(";") { p ->
                    "${p.id}:locked=${app.repo.engine.lockStatus(s, p, now)?.reason}:apps=${p.blockedPackages.size}"
                } + ";tags=${s.tags.size};emergency=${app.repo.engine.emergencyRemaining(s, now)}" +
                    ";attempts=${s.stats.blockedAttempts.values.sum()};bypass=${s.stats.bypassDays.size}"
            }
            else -> {
                val uid = intent.getStringExtra("uid")?.hexToBytes() ?: return
                val payload = intent.getStringExtra("payload")?.hexToBytes()
                intent.getStringExtra("pair")?.let { label ->
                    app.tags.startPairing(PairingRequest(intent.getStringExtra("profile") ?: "default", label))
                }
                app.tags.handleRaw(uid, payload).toString()
            }
        }
        Log.i("DebugTag", result)
        resultData = result
    }
}
