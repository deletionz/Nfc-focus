package app.nfcfocus

import app.nfcfocus.core.FocusEngine
import app.nfcfocus.core.TagSigner
import app.nfcfocus.core.hexToBytes
import app.nfcfocus.data.StateRepository
import java.io.File
import java.time.ZoneId

object TestUtil {
    /** Öffentlicher DEV-Key aus dem Repo – passt zum Debug-BuildConfig. */
    val devSigner: TagSigner by lazy {
        val f = listOf(File("../dev-keys/DEV-ONLY.privkey"), File("dev-keys/DEV-ONLY.privkey")).first { it.exists() }
        TagSigner(f.readText().trim().hexToBytes())
    }

    class Clock(var now: Long = 1_764_500_000_000L) { fun advance(ms: Long) { now += ms } }

    fun repo(dir: File, clock: Clock = Clock()) =
        StateRepository(File(dir, "state.json"), FocusEngine(ZoneId.of("Europe/Berlin"))) { clock.now }
}
