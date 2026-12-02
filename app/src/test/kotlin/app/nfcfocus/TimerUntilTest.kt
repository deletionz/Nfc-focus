package app.nfcfocus

import app.nfcfocus.ui.minutesUntilClock
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TimerUntilTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun t(d: Int, h: Int, m: Int, mo: Int = 12) = LocalDateTime.of(2026, mo, d, h, m).atZone(zone).toInstant().toEpochMilli()

    @Test fun `heute spaeter`() = assertEquals(8 * 60 + 30, minutesUntilClock(t(2, 9, 0), 17, 30, zone))
    @Test fun `uhrzeit schon vorbei - morgen`() = assertEquals(23 * 60, minutesUntilClock(t(2, 18, 0), 17, 0, zone))
    @Test fun `gleiche minute - morgen`() = assertEquals(24 * 60, minutesUntilClock(t(2, 17, 0), 17, 0, zone))
    @Test fun `ueber mitternacht`() = assertEquals(7 * 60, minutesUntilClock(t(2, 23, 0), 6, 0, zone))
    @Test fun `zeitumstellung maerz - eine stunde weniger`() =
        assertEquals(6 * 60, minutesUntilClock(t(28, 23, 0, mo = 3).let { LocalDateTime.of(2026, 3, 28, 23, 0).atZone(zone).toInstant().toEpochMilli() }, 6, 0, zone))
}
