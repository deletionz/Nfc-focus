package app.nfcfocus.data

import android.util.AtomicFile
import android.util.Log
import app.nfcfocus.core.Decision
import app.nfcfocus.core.EngineState
import app.nfcfocus.core.Event
import app.nfcfocus.core.FocusEngine
import app.nfcfocus.core.Outcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Einzige Quelle der Wahrheit. Thread-sicher (synchronized), atomare Persistenz.
 * Der Zustand im Speicher ändert sich sofort; das Schreiben auf Disk läuft auf einem
 * eigenen Thread (neuester Stand gewinnt), damit der Main-Thread/Sperrdienst nie auf I/O wartet.
 */
class StateRepository(
    file: File,
    val engine: FocusEngine,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val atomic = AtomicFile(file)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    fun now(): Long = clock()

    /** Nur Tests/Screenshots: Zustand direkt setzen (z. B. mit Sitzungen in der Vergangenheit). */
    @androidx.annotation.VisibleForTesting
    internal fun replaceState(s: EngineState) { _state.value = s }

    @Synchronized
    fun dispatch(event: Event): Outcome {
        val before = _state.value
        val out = engine.reduce(before, event, clock())
        if (out.state != before) {
            _state.value = out.state
            scheduleWrite(out.state)
        }
        return out
    }

    private val pending = java.util.concurrent.atomic.AtomicReference<EngineState?>(null)
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "state-writer").apply { isDaemon = true }
    }

    private fun scheduleWrite(s: EngineState) {
        if (pending.getAndSet(s) == null) writer.execute {
            val latest = pending.getAndSet(null) ?: return@execute
            runCatching { persist(latest) }.onFailure { Log.e(TAG, "Speichern fehlgeschlagen", it) }
        }
    }

    /** Wartet, bis alle ausstehenden Schreibvorgänge erledigt sind (Tests, onTrimMemory). */
    fun flush() {
        writer.submit {}.get()
        pending.getAndSet(null)?.let { persist(it) }
    }

    fun decide(pkg: String): Decision = engine.decide(_state.value, pkg, clock())

    private fun load(): EngineState = try {
        if (!atomic.baseFile.exists()) EngineState()
        else EngineState.decode(atomic.readFully().decodeToString())
    } catch (e: Exception) {
        // Korrupte Datei: sichern statt still verlieren
        Log.e(TAG, "State unlesbar, starte neu", e)
        runCatching { atomic.baseFile.copyTo(File(atomic.baseFile.path + ".corrupt"), overwrite = true) }
        EngineState()
    }

    private fun persist(s: EngineState) {
        val out = atomic.startWrite()
        try {
            out.write(s.encode().encodeToByteArray())
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    companion object { private const val TAG = "StateRepository" }
}
