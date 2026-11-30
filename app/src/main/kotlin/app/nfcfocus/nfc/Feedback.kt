package app.nfcfocus.nfc

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

object Feedback {
    fun of(ctx: Context, r: ScanResult) {
        val v = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
        v ?: return
        val pattern = when (r) {
            is ScanResult.Locked -> longArrayOf(0, 60, 80, 60)
            is ScanResult.Unlocked, is ScanResult.Paired -> longArrayOf(0, 40)
            is ScanResult.Rejected -> longArrayOf(0, 200)
        }
        runCatching { v.vibrate(VibrationEffect.createWaveform(pattern, -1)) }
    }
}
