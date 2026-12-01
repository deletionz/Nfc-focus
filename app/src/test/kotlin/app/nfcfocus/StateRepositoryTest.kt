package app.nfcfocus

import app.nfcfocus.core.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class StateRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `state ueberlebt Neustart`() {
        val dir = tmp.newFolder()
        val r1 = TestUtil.repo(dir)
        r1.dispatch(Event.PairTag("AA", 1, "t", "default"))
        r1.dispatch(Event.TagScanned("AA"))
        r1.flush()
        val r2 = TestUtil.repo(dir)
        assertEquals(r1.state.value, r2.state.value)
        assertTrue(r2.state.value.runtimeOf("default").manualLock != null)
    }

    @Test fun `korrupte Datei wird gesichert`() {
        val dir = tmp.newFolder()
        File(dir, "state.json").writeText("{kaputt")
        val r = TestUtil.repo(dir)
        assertEquals(1, r.state.value.profiles.size)
        assertTrue(File(dir, "state.json.corrupt").exists())
    }

    @Test fun `viele schnelle Events landen vollstaendig auf Disk`() {
        val dir = tmp.newFolder()
        val r = TestUtil.repo(dir)
        repeat(200) { r.dispatch(Event.BlockedAttempt("x")) }
        r.flush()
        assertEquals(200, TestUtil.repo(dir).state.value.stats.blockedAttempts.values.sum())
    }
}
