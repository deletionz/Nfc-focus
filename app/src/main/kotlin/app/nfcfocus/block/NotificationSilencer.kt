package app.nfcfocus.block

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.nfcfocus.data.StateRepository
import app.nfcfocus.focusApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/**
 * Stellt Benachrichtigungen gesperrter Apps während einer Sperre zurück (snooze) – nichts wird gelöscht.
 */
class NotificationSilencer : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onListenerConnected() {
        connected = true
        // Bei jeder Zustandsänderung (z.B. Sperre beginnt) vorhandene Benachrichtigungen prüfen
        scope.launch { focusApp.repo.state.collect { sweep() } }
    }

    override fun onListenerDisconnected() {
        connected = false
        scope.coroutineContext.cancelChildren()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn?.let(::handle)
    }

    private fun sweep() {
        runCatching { activeNotifications }.getOrNull()?.forEach(::handle)
    }

    private fun handle(sbn: StatusBarNotification) {
        val ms = SilenceDecider.snoozeMs(focusApp.repo, packageName, sbn.packageName,
            sbn.isOngoing, sbn.notification?.category) ?: return
        runCatching { snoozeNotification(sbn.key, ms) }
            .onSuccess { Log.d(TAG, "Zurückgestellt: ${sbn.packageName} für ${ms / 1000}s") }
            .onFailure { Log.w(TAG, "Snooze fehlgeschlagen", it) }
    }

    override fun onDestroy() { scope.coroutineContext.cancelChildren(); super.onDestroy() }

    companion object {
        private const val TAG = "NotificationSilencer"
        @Volatile var connected = false
            private set
    }
}

/** Android-freie Entscheidung – testbar. */
object SilenceDecider {
    /** Nie zurückstellen: laufende Benachrichtigungen (Musik, Navigation), Anrufe, Wecker, eigene. */
    private val NEVER = setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_NAVIGATION)

    fun snoozeMs(repo: StateRepository, ownPkg: String, pkg: String, ongoing: Boolean, category: String?): Long? {
        if (pkg.startsWith(ownPkg.substringBefore(".debug").substringBefore(".admin"))) return null
        if (ongoing || category in NEVER) return null
        val now = repo.now()
        val until = repo.engine.silenceUntil(repo.state.value, pkg, now) ?: return null
        return (until - now).takeIf { it >= 1000 }
    }
}
