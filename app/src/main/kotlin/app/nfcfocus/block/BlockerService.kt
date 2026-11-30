package app.nfcfocus.block

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import app.nfcfocus.core.Decision
import app.nfcfocus.core.Event
import app.nfcfocus.data.StateRepository
import app.nfcfocus.focusApp

/**
 * Erkennt die Vordergrund-App und blockiert gesperrte Apps.
 * Liest KEINE Fensterinhalte (canRetrieveWindowContent=false).
 */
class BlockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var policy: BlockPolicy

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> policy.onScreenOff()
                Intent.ACTION_USER_PRESENT -> policy.recheck()
            }
        }
    }

    private val periodic = object : Runnable {
        override fun run() {
            policy.recheck()
            handler.postDelayed(this, RECHECK_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        policy = BlockPolicy(focusApp.repo, packageName, ::launchBlockScreen)
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        })
        handler.postDelayed(periodic, RECHECK_MS)
        running = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (!::policy.isInitialized) return
        policy.onForeground(pkg)
    }

    private fun launchBlockScreen(pkg: String, decision: Decision) {
        performGlobalAction(GLOBAL_ACTION_HOME)
        startActivity(BlockActivity.intent(this, pkg, decision).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
        ))
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    companion object {
        const val RECHECK_MS = 15_000L
        @Volatile var running = false
            private set
    }
}

/**
 * Android-freie Logik des Dienstes – separat testbar.
 */
class BlockPolicy(
    private val repo: StateRepository,
    private val ownPackage: String,
    private val block: (String, Decision) -> Unit,
) {
    private var current: String? = null
    private var since: Long = 0

    fun onForeground(pkg: String) {
        // Overlays (Tastatur, Benachrichtigungsleiste): App im Hintergrund bleibt "aktuell"
        if (pkg in TRANSIENT) return
        if (pkg.startsWith(ownPackage)) { flush(null); return }
        if (pkg != current) flush(pkg)
        evaluate(pkg)
    }

    fun onScreenOff() = flush(null)

    fun recheck() {
        val pkg = current ?: return
        flush(pkg)
        evaluate(pkg)
    }

    private fun evaluate(pkg: String) {
        repo.dispatch(Event.Tick)
        when (val d = repo.decide(pkg)) {
            Decision.Allow -> Unit
            is Decision.Block -> {
                repo.dispatch(Event.BlockedAttempt(pkg))
                flush(null)
                block(pkg, d)
            }
            is Decision.Pause -> { flush(null); block(pkg, d) }
        }
    }

    /** Bisherige Vordergrundzeit verbuchen und auf [next] umschalten. */
    private fun flush(next: String?) {
        val now = repo.now()
        val prev = current
        if (prev != null && hasLimit(prev)) {
            val delta = (now - since).coerceIn(0, MAX_DELTA_MS)
            if (delta > 0) repo.dispatch(Event.UsageTick(prev, delta))
        }
        current = next
        since = now
    }

    private fun hasLimit(pkg: String): Boolean {
        val s = repo.state.value
        return s.settings.features.dailyLimits && s.profiles.any { pkg in it.dailyLimitsMinutes }
    }

    companion object {
        /** Lücken (z.B. Dienst pausiert) nicht als Nutzung werten. */
        const val MAX_DELTA_MS = 60_000L
        val TRANSIENT = setOf("com.android.systemui", "android", "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin", "com.touchtype.swiftkey")
    }
}
