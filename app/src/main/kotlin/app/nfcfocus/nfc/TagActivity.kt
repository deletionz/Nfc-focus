package app.nfcfocus.nfc

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.nfcfocus.focusApp
import app.nfcfocus.ui.FocusTheme
import app.nfcfocus.ui.ScanCelebration
import app.nfcfocus.ui.toCelebration

/** Verarbeitet Tag-Scans, wenn die App nicht im Vordergrund ist – mit kurzem Bestätigungs-Moment. */
class TagActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val result = handle(intent) ?: return finish()
        Feedback.of(this, result)
        val c = result.toCelebration()
        if (c == null) {
            Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            finish(); return
        }
        setContent { FocusTheme { ScanCelebration(c, onDone = { finish() }) } }
    }

    private fun handle(intent: Intent?): ScanResult? {
        intent ?: return null
        val tag: Tag? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        val uid = tag?.id ?: return null
        val msgs = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)?.filterIsInstance<NdefMessage>()?.toTypedArray()
        return focusApp.tags.handle(uid, msgs?.firstOrNull())
    }
}
