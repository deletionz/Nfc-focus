package app.nfcfocus.block

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.launch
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
    private lateinit var heartbeat: Heartbeat
    private lateinit var overlay: BlockOverlay
    private var grayscale: GrayscaleController? = null
    private var stateJob: kotlinx.coroutines.Job? = null

    private fun updateGrayscale() {
        val repo = focusApp.repo
        grayscale?.apply(repo.engine.shouldGrayscale(repo.state.value, repo.now()))
    }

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
            heartbeat.beat()
            focusApp.repo.dispatch(Event.Tick) // Timer-Ende erkennen -> Graustufen aus
            updateGrayscale()
            policy.recheck()
            handler.postDelayed(this, RECHECK_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlay = BlockOverlay(this, focusApp.repo, goHome = { performGlobalAction(GLOBAL_ACTION_HOME) })
        val filter = app.nfcfocus.data.AppFilter(this)
        policy = BlockPolicy(focusApp.repo, packageName, ::launchBlockScreen, filter::isBlockable)
        heartbeat = Heartbeat(getSharedPreferences("heartbeat", MODE_PRIVATE))
        // Lücke seit letztem Lebenszeichen ohne Geräte-Neustart = Dienst wurde gestoppt (z.B. "Stoppen erzwingen")
        if (heartbeat.wasInterrupted(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())) {
            focusApp.repo.dispatch(Event.BypassDetected)
        }
        heartbeat.beat()
        grayscale = GrayscaleController(AndroidSecureSettings(this), getSharedPreferences("grayscale", MODE_PRIVATE))
        // Graustufen folgen dem Sperrzustand (Sperre beginnt/endet)
        stateJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            focusApp.repo.state.collect { updateGrayscale() }
        }
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        })
        handler.postDelayed(periodic, RECHECK_MS)
        running = true
        android.util.Log.i(TAG, "Sperrdienst verbunden")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (!::policy.isInitialized) { android.util.Log.w(TAG, "Event vor onServiceConnected: $pkg"); return }
        android.util.Log.d(TAG, "Vordergrund: $pkg")
        if (overlay.isShowing) {
            // Weitere Fenster derselben App / eigene / Systemoverlays: Overlay bleibt, nicht doppelt zählen
            if (pkg == overlay.shownFor || pkg.startsWith(packageName) || pkg in BlockPolicy.TRANSIENT) return
            overlay.hide() // Nutzer ist woanders hin gewechselt
        }
        policy.onForeground(pkg)
    }

    private fun launchBlockScreen(pkg: String, decision: Decision) {
        android.util.Log.i(TAG, "Blockiere $pkg: $decision")
        overlay.show(pkg, decision)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        running = false
        if (::overlay.isInitialized) overlay.destroy()
        stateJob?.cancel()
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BlockerService"
        const val RECHECK_MS = 15_000L
        @Volatile var running = false
            private set
    }
}

/** Lebenszeichen des Dienstes, um Unterbrechungen (Force-Stop) zu erkennen. */
class Heartbeat(private val prefs: android.content.SharedPreferences) {
    fun beat(now: Long = System.currentTimeMillis()) { prefs.edit().putLong(KEY, now).apply() }

    /**
     * true, wenn das letzte Lebenszeichen länger als [GAP_MS] her ist UND das Gerät in dieser Zeit
     * nicht neu gestartet wurde (sonst wäre die Lücke durch Ausschalten erklärt).
     */
    fun wasInterrupted(now: Long, uptime: Long): Boolean {
        val last = prefs.getLong(KEY, 0)
        if (last == 0L) return false
        val gap = now - last
        return gap > GAP_MS && uptime > gap
    }

    companion object {
        private const val KEY = "last"
        const val GAP_MS = 2 * 60_000L
    }
}

/**
 * Android-freie Logik des Dienstes – separat testbar.
 */
class BlockPolicy(
    private val repo: StateRepository,
    private val ownPackage: String,
    private val block: (String, Decision) -> Unit,
    /** false für Startbildschirm, Telefon, Einstellungen, Systemdialoge … (siehe AppFilter) */
    private val isBlockable: (String) -> Boolean = { true },
) {
    private var current: String? = null
    private var since: Long = 0

    fun onForeground(pkg: String) {
        // Overlays (Tastatur, Benachrichtigungsleiste): App im Hintergrund bleibt "aktuell"
        if (pkg in TRANSIENT) return
        if (pkg.startsWith(ownPackage)) { flush(null); return }
        if (pkg != current) flush(pkg)
        if (!isBlockable(pkg)) return
        evaluate(pkg)
    }

    fun onScreenOff() = flush(null)

    fun recheck() {
        val pkg = current ?: return
        flush(pkg)
        if (!isBlockable(pkg)) return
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
