package app.nfcfocus

import android.app.Application
import app.nfcfocus.core.FocusEngine
import app.nfcfocus.core.TagVerifier
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.data.StateRepository
import app.nfcfocus.nfc.TagProcessor
import java.io.File

class FocusApp : Application() {
    lateinit var repo: StateRepository
        private set
    lateinit var tags: TagProcessor
        private set

    override fun onCreate() {
        super.onCreate()
        init(File(filesDir, "state.json"))
    }

    /** Für Tests separat aufrufbar. */
    fun init(stateFile: File) {
        repo = StateRepository(stateFile, FocusEngine())
        val key = BuildConfig.TAG_PUBLIC_KEY
        tags = TagProcessor(repo, if (key.length == 64) TagVerifier(key.hexToBytes()) else null)
    }
}

val android.content.Context.focusApp: FocusApp get() = applicationContext as FocusApp
