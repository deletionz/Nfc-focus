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
 * Events sind klein und selten -> synchrones Schreiben ist ok und verhindert Datenverlust bei Kill.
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

    @Synchronized
    fun dispatch(event: Event): Outcome {
        val before = _state.value
        val out = engine.reduce(before, event, clock())
        if (out.state != before) {
            persist(out.state)
            _state.value = out.state
        }
        return out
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
