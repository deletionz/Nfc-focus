package app.nfcfocus.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.focusApp

/**
 * adb shell am broadcast -n app.nfcfocus.debug/app.nfcfocus.debug.DebugTagReceiver --es uid 04AABB.. --es payload <hex>
 * Simuliert einen Tag-Scan über denselben Codepfad wie echtes NFC. Existiert nur im Debug-Build. */
class DebugTagReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val uid = intent.getStringExtra("uid")?.hexToBytes() ?: return
        val payload = intent.getStringExtra("payload")?.hexToBytes()
        // Optional: vorher Kopplungsmodus starten (--es pair "Name")
        intent.getStringExtra("pair")?.let { label ->
            ctx.focusApp.tags.startPairing(app.nfcfocus.nfc.PairingRequest(intent.getStringExtra("profile") ?: "default", label))
        }
        val r = ctx.focusApp.tags.handleRaw(uid, payload)
        Log.i("DebugTag", r.toString())
        resultData = r.toString()
    }
}
