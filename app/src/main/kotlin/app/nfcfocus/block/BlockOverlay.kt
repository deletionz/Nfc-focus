package app.nfcfocus.block

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.nfcfocus.core.Decision
import app.nfcfocus.core.Effect
import app.nfcfocus.core.Event
import app.nfcfocus.data.StateRepository
import app.nfcfocus.ui.FocusTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Sperrbildschirm als Accessibility-Overlay direkt über der gesperrten App.
 * Kein Activity-Start -> keine Hintergrund-Start-Sperre, kein Wettlauf mit "Home".
 */
class BlockOverlay(
    private val ctx: Context,
    private val repo: StateRepository,
    private val goHome: () -> Unit,
    private val windowType: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var view: FrameLayout? = null
    /** Undurchsichtiger Hintergrund UNTER Status-/Navigationsleiste, aber über der gesperrten App. */
    private var backdrop: android.view.View? = null
    private var owner: OverlayOwner? = null
    private var watcher: Job? = null

    /** Paket, über dem das Overlay gerade liegt. */
    var shownFor: String? = null
        private set

    val isShowing get() = view != null

    @androidx.annotation.VisibleForTesting
    internal val currentView: android.view.View? get() = view

    fun show(pkg: String, decision: Decision) {
        if (shownFor == pkg && view != null) return
        hide()
        val label = runCatching {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)

        val o = OverlayOwner().also { it.start() }
        val compose = ComposeView(ctx).apply {
            setContent {
                FocusTheme {
                    when (decision) {
                        is Decision.Pause -> PauseContent(label, decision.seconds,
                            onCancel = { home() },
                            onOpen = { repo.dispatch(Event.PausePassed(pkg)); hide() })
                        else -> {
                            val state by repo.state.collectAsState()
                            val current = repo.engine.decide(state, pkg, repo.now()) as? Decision.Block
                            val now = repo.now()
                            BlockContent(label, current ?: decision as? Decision.Block,
                                repo.engine.emergencyRemaining(state, now),
                                hasTag = state.tags.isNotEmpty(),
                                periodText = state.settings.emergencyPeriod.current,
                                stats = FocusStats(repo.engine.focusMillisToday(state, now),
                                    repo.engine.currentStreak(state, now), repo.engine.blockedAttemptsToday(state, now)),
                                quote = quoteFor(pkg, java.time.LocalDate.now().toString()),
                                onHome = { home() },
                                onEmergency = {
                                    val out = repo.dispatch(Event.EmergencyUnlock)
                                    if (out.effects.any { it is Effect.Unlocked }) null else "Keine Notfall-Entsperrungen mehr übrig."
                                })
                        }
                    }
                }
            }
        }
        val root = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) home()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        root.setViewTreeLifecycleOwner(o)
        root.setViewTreeSavedStateRegistryOwner(o)
        root.setViewTreeViewModelStoreOwner(o)
        root.addView(compose)

        val lp = layoutParams()

        // Zuerst der Hintergrund (falls "Über anderen Apps einblenden" erlaubt): verdeckt auch den Bereich
        // hinter der durchsichtigen Navigationsleiste, ohne deren Tasten zu verdecken.
        showBackdrop()
        try {
            wm.addView(root, lp)
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Overlay konnte nicht angezeigt werden", e)
            o.stop(); goHome(); return
        }
        view = root; owner = o; shownFor = pkg

        // Sperre vorbei (Tag, Timer, Notfall) -> Overlay schließen
        if (decision is Decision.Block) watcher = scope.launch {
            repo.state.collect { s -> if (repo.engine.decide(s, pkg, repo.now()) !is Decision.Block) hide() }
        }
    }

    /** Bildschirmbereich ohne Status-/Navigationsleiste und Kamera-Aussparung. */
    data class Frame(val x: Int, val y: Int, val width: Int, val height: Int)

    @androidx.annotation.VisibleForTesting
    internal fun contentFrame(): Frame {
        if (android.os.Build.VERSION.SDK_INT >= 30) runCatching {
            val m = wm.currentWindowMetrics
            val t = android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
            val i = m.windowInsets.getInsetsIgnoringVisibility(t)
            frameFrom(m.bounds.width(), m.bounds.height(), i.left, i.top, i.right, i.bottom)?.let { return it }
        }
        // Fallback: Systemmaße
        val res = ctx.resources
        fun dim(name: String): Int {
            val id = res.getIdentifier(name, "dimen", "android")
            return if (id > 0) res.getDimensionPixelSize(id) else 0
        }
        val dm = res.displayMetrics
        val status = dim("status_bar_height")
        val nav = dim("navigation_bar_height")
        return Frame(0, status, dm.widthPixels, dm.heightPixels - status - nav)
    }

    /**
     * Fenster exakt im Inhaltsbereich: Status- und Navigationsleiste bleiben frei und bedienbar
     * (nie ohne Ausweg einsperren). Die gesperrte App bleibt trotzdem komplett verdeckt.
     */
    @androidx.annotation.VisibleForTesting
    internal fun layoutParams(): WindowManager.LayoutParams {
        val f = contentFrame()
        // NOT_TOUCH_MODAL: Berührungen AUSSERHALB des Overlays (Navigations-/Statusleiste) gehen ans System.
        // Ohne das Flag fängt ein fokussierbares Fenster sämtliche Touches ab -> Leiste sichtbar, aber tot.
        return WindowManager.LayoutParams(f.width, f.height, windowType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.OPAQUE).apply {
            gravity = Gravity.TOP or Gravity.START
            x = f.x; y = f.y
            title = WINDOW_TITLE
            if (android.os.Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0 // Rahmen ist bereits explizit gesetzt
        }
    }

    fun hide() {
        watcher?.cancel(); watcher = null
        view?.let { runCatching { wm.removeView(it) } }
        backdrop?.let { runCatching { wm.removeView(it) } }
        backdrop = null
        owner?.stop()
        view = null; owner = null; shownFor = null
    }

    private fun home() { goHome(); hide() }

    @androidx.annotation.VisibleForTesting
    internal val backdropView: android.view.View? get() = backdrop

    private fun showBackdrop() {
        if (!canDrawOverlays()) return
        val v = android.view.View(ctx).apply { setBackgroundColor(android.graphics.Color.parseColor(BACKDROP_COLOR)) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, // liegt unter den Systemleisten
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "NfcFocusBackdrop"
            if (android.os.Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            if (android.os.Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        runCatching { wm.addView(v, lp); backdrop = v }
            .onFailure { android.util.Log.w(TAG, "Hintergrund nicht möglich", it) }
    }

    private fun canDrawOverlays() = android.provider.Settings.canDrawOverlays(ctx)

    fun destroy() { hide(); scope.cancel() }

    companion object {
        /** Inhaltsbereich aus Displaygröße und Leisten-Insets; null bei unplausiblen Werten. */
        fun frameFrom(w: Int, h: Int, left: Int, top: Int, right: Int, bottom: Int): Frame? {
            val fw = w - left - right; val fh = h - top - bottom
            return if (w <= 0 || h <= 0 || fw <= 0 || fh <= 0) null else Frame(left, top, fw, fh)
        }

        private const val TAG = "BlockOverlay"
        const val WINDOW_TITLE = "NfcFocusBlockOverlay"
        /** = Palette.Background */
        const val BACKDROP_COLOR = "#0F1019"
    }
}

/** Minimaler Lifecycle für Compose außerhalb einer Activity. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    fun start() {
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
