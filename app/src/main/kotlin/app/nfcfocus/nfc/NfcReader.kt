package app.nfcfocus.nfc

import android.app.Activity
import android.nfc.NfcAdapter

/** Reader-Mode für Activities im Vordergrund (zuverlässiger als Intent-Dispatch). */
class NfcReader(private val activity: Activity, private val onResult: (ScanResult) -> Unit) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)

    val available get() = adapter != null
    val enabled get() = adapter?.isEnabled == true

    fun enable() {
        val a = adapter ?: return
        val app = activity.application as app.nfcfocus.FocusApp
        a.enableReaderMode(activity, { tag ->
            val r = app.tags.handle(tag)
            Feedback.of(activity, r)
            activity.runOnUiThread { onResult(r) }
        }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V, null)
    }

    fun disable() { runCatching { adapter?.disableReaderMode(activity) } }
}
