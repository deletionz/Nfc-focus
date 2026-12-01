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
                            BlockContent(label, current ?: decision as? Decision.Block,
                                repo.engine.emergencyRemaining(state, repo.now()),
                                hasTag = state.tags.isNotEmpty(),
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

    /**
     * Vollbild OHNE Status- und Navigationsleiste: Home/Übersicht/Zurück bleiben immer bedienbar
     * (nie ohne Ausweg einsperren). Die gesperrte App bleibt trotzdem komplett verdeckt.
     */
    @androidx.annotation.VisibleForTesting
    internal fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, windowType,
        0, PixelFormat.OPAQUE,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = WINDOW_TITLE
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            fitInsetsTypes = android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
        } else {
            // Ältere Android-Versionen: Navigationsleiste per Höhe aussparen
            val navId = ctx.resources.getIdentifier("navigation_bar_height", "dimen", "android")
            val nav = if (navId > 0) ctx.resources.getDimensionPixelSize(navId) else 0
            height = ctx.resources.displayMetrics.heightPixels - nav
        }
    }

    fun hide() {
        watcher?.cancel(); watcher = null
        view?.let { runCatching { wm.removeView(it) } }
        owner?.stop()
        view = null; owner = null; shownFor = null
    }

    private fun home() { goHome(); hide() }

    fun destroy() { hide(); scope.cancel() }

    companion object {
        private const val TAG = "BlockOverlay"
        const val WINDOW_TITLE = "NfcFocusBlockOverlay"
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
