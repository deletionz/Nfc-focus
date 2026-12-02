package app.nfcfocus.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class FocusEngineTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val engine = FocusEngine(zone)
    private val IG = "com.instagram.android"
    private val TAG = "04AABBCCDDEEFF"
    private val MIN = 60_000L

    private fun t(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private val now = t(2026, 11, 30, 12) // Montag

    private fun base(features: FeatureFlags = FeatureFlags(), schedules: List<Schedule> = emptyList(),
                     limits: Map<String, Int> = emptyMap(), pause: Set<String> = emptySet()): EngineState {
        var s = EngineState(settings = Settings(features = features))
        s = s.copy(profiles = listOf(s.profiles[0].copy(
            blockedPackages = setOf(IG), schedules = schedules,
            dailyLimitsMinutes = limits, mindfulPausePackages = pause,
        )))
        return engine.reduce(s, Event.PairTag(TAG, 1, "Schreibtisch", EngineState.DEFAULT_PROFILE_ID), now).state
    }

    private fun EngineState.on(e: Event, at: Long = now) = engine.reduce(this, e, at)

    @Test fun `toggle sperrt und entsperrt`() {
        val s0 = base()
        assertEquals(Decision.Allow, engine.decide(s0, IG, now))
        val o1 = s0.on(Event.TagScanned(TAG))
        assertEquals(listOf(Effect.Locked("default", null)), o1.effects)
        val d = engine.decide(o1.state, IG, now + MIN)
        assertTrue(d is Decision.Block && d.reason == LockReason.TAG)
        assertEquals(Decision.Allow, engine.decide(o1.state, "com.android.dialer", now))
        val o2 = o1.state.on(Event.TagScanned(TAG), now + 30 * MIN)
        assertEquals(listOf(Effect.Unlocked(listOf("default"))), o2.effects)
        assertEquals(Decision.Allow, engine.decide(o2.state, IG, now + 31 * MIN))
        assertEquals(1, o2.state.stats.sessions.size)
        assertEquals(30 * MIN, o2.state.stats.sessions[0].let { it.end - it.start })
    }

    @Test fun `unbekannter Tag`() {
        assertEquals(listOf(Effect.TagNotPaired), base().on(Event.TagScanned("DEAD")).effects)
    }

    @Test fun `tag umkoppeln auf anderes Profil`() {
        var s = base().copy(settings = Settings(features = FeatureFlags(multipleProfiles = true)))
        s = s.on(Event.UpsertProfile(Profile("work", "Arbeit", blockedPackages = setOf("com.tiktok")))).state
        s = s.on(Event.PairTag(TAG, 1, "x", "work")).state
        assertEquals(setOf(TAG), s.profile("work")!!.tagIds)
        assertTrue(s.profile("default")!!.tagIds.isEmpty())
        assertEquals(1, s.tags.size)
        s = s.on(Event.UnpairTag(TAG)).state
        assertTrue(s.tags.isEmpty() && s.profiles.all { it.tagIds.isEmpty() })
    }

    @Test fun `timer laeuft ab und Tag beendet frueher`() {
        val s = base().on(Event.StartTimer("default", 60)).state
        assertTrue(engine.decide(s, IG, now + 59 * MIN) is Decision.Block)
        assertEquals(Decision.Allow, engine.decide(s, IG, now + 60 * MIN))
        val expired = s.on(Event.Tick, now + 61 * MIN)
        assertEquals(listOf(Effect.Unlocked(listOf("default"))), expired.effects)
        assertEquals(60 * MIN, expired.state.stats.sessions.single().let { it.end - it.start })
        val early = s.on(Event.TagScanned(TAG), now + 10 * MIN)
        assertTrue(early.effects.single() is Effect.Unlocked)
    }

    @Test fun `timer verkuerzt nie`() {
        val s = base().on(Event.StartTimer("default", 120)).state
        val o = s.on(Event.StartTimer("default", 30))
        assertEquals(Effect.Locked("default", now + 120 * MIN), o.effects.single())
        val tagLocked = base().on(Event.TagScanned(TAG)).state
        assertEquals(listOf(Effect.AlreadyLocked), tagLocked.on(Event.StartTimer("default", 30)).effects)
        assertEquals(listOf(Effect.Error("Dauer muss > 0 sein")), base().on(Event.StartTimer("default", 0)).effects)
    }

    @Test fun `zeitplan ueber Mitternacht`() {
        // Mo-Fr 22:00-07:00
        val s = base(schedules = listOf(Schedule("n", (1..5).toSet(), 22 * 60, 7 * 60)))
        assertEquals(Decision.Allow, engine.decide(s, IG, t(2026, 11, 30, 21, 59)))
        assertTrue(engine.decide(s, IG, t(2026, 11, 30, 23)) is Decision.Block)
        val d = engine.decide(s, IG, t(2026, 12, 1, 6, 59)) as Decision.Block
        assertEquals(LockReason.SCHEDULE, d.reason)
        assertEquals(t(2026, 12, 1, 7), d.until)
        assertEquals(Decision.Allow, engine.decide(s, IG, t(2026, 12, 1, 7)))
        // Fr 23:00 gesperrt, Sa 06:00 auch (Fenster begann Fr), So 23:00 nicht
        assertTrue(engine.decide(s, IG, t(2026, 12, 5, 6)) is Decision.Block)
        assertEquals(Decision.Allow, engine.decide(s, IG, t(2026, 12, 6, 23)))
    }

    @Test fun `zeitplan per Tag aufheben gilt nur fuer dieses Fenster`() {
        val s = base(schedules = listOf(Schedule("n", (1..7).toSet(), 22 * 60, 7 * 60)))
        val o = s.on(Event.TagScanned(TAG), t(2026, 11, 30, 23))
        assertTrue(o.effects.single() is Effect.Unlocked)
        assertEquals(Decision.Allow, engine.decide(o.state, IG, t(2026, 12, 1, 3)))
        assertTrue(engine.decide(o.state, IG, t(2026, 12, 1, 22, 30)) is Decision.Block)
    }

    @Test fun `zeitplan deaktiviert via Feature-Flag`() {
        val s = base(features = FeatureFlags(schedules = false), schedules = listOf(Schedule("a", (1..7).toSet(), 0, 0)))
        assertEquals(Decision.Allow, engine.decide(s, IG, now))
    }

    @Test fun `zeitplan ueber Zeitumstellung`() {
        // 29.03.2026: 02:00 -> 03:00. Fenster So 01:00-05:00 dauert real 3h
        val s = base(schedules = listOf(Schedule("dst", setOf(7), 60, 300)))
        val d = engine.decide(s, IG, t(2026, 3, 29, 4)) as Decision.Block
        assertEquals(t(2026, 3, 29, 5), d.until)
    }

    @Test fun `tageslimit und reset um Mitternacht`() {
        val s0 = base(features = FeatureFlags(dailyLimits = true), limits = mapOf("com.tiktok" to 30))
        val s1 = s0.on(Event.UsageTick("com.tiktok", 29 * MIN)).state
        assertEquals(Decision.Allow, engine.decide(s1, "com.tiktok", now))
        val s2 = s1.on(Event.UsageTick("com.tiktok", MIN)).state
        val d = engine.decide(s2, "com.tiktok", now) as Decision.Block
        assertEquals(LockReason.DAILY_LIMIT, d.reason)
        assertEquals(Decision.Allow, engine.decide(s2, "com.tiktok", t(2026, 12, 1, 0, 1)))
        // Tag hebt Limit für heute auf
        val o = s2.on(Event.TagScanned(TAG))
        assertTrue(o.effects.single() is Effect.Unlocked)
        assertEquals(Decision.Allow, engine.decide(o.state, "com.tiktok", now))
    }

    @Test fun `negative Usage wird ignoriert`() {
        val s = base().on(Event.UsageTick(IG, -5)).state
        assertNull(s.usage.millis[IG])
    }

    @Test fun `notfall kontingent pro Monat`() {
        var s = base().let { it.copy(settings = it.settings.copy(emergencyPeriod = EmergencyPeriod.MONTH)) }
        assertEquals(listOf(Effect.NothingLocked), s.on(Event.EmergencyUnlock).effects)
        repeat(3) { i ->
            s = s.on(Event.TagScanned(TAG)).state
            val o = s.on(Event.EmergencyUnlock)
            assertEquals(Effect.EmergencyUsed(2 - i), o.effects.last())
            s = o.state
        }
        s = s.on(Event.TagScanned(TAG)).state
        assertEquals(listOf(Effect.EmergencyExhausted), s.on(Event.EmergencyUnlock).effects)
        // Neuer Monat
        val dec = t(2026, 12, 1, 12)
        assertEquals(3, engine.emergencyRemaining(s, dec))
        assertTrue(s.on(Event.EmergencyUnlock, dec).effects.last() is Effect.EmergencyUsed)
        assertEquals(3, s.stats.emergencyUnlocksTotal)
    }

    @Test fun `achtsamkeits-pause`() {
        val s = base(features = FeatureFlags(mindfulPause = true), pause = setOf("com.youtube"))
        assertEquals(Decision.Pause(10), engine.decide(s, "com.youtube", now))
        val passed = s.on(Event.PausePassed("com.youtube")).state
        assertEquals(Decision.Allow, engine.decide(passed, "com.youtube", now + 4 * MIN))
        assertEquals(Decision.Pause(10), engine.decide(passed, "com.youtube", now + 6 * MIN))
        // Sperre hat Vorrang vor Pause
        val both = base(features = FeatureFlags(mindfulPause = true), pause = setOf(IG)).on(Event.TagScanned(TAG)).state
        assertTrue(engine.decide(both, IG, now) is Decision.Block)
    }

    @Test fun `streak und bypass`() {
        var s = base()
        for (day in 27..30) {
            s = s.on(Event.TagScanned(TAG), t(2026, 11, day, 10)).state
            s = s.on(Event.TagScanned(TAG), t(2026, 11, day, 11)).state
        }
        assertEquals(4, engine.currentStreak(s, now))
        // Heute noch keine Session -> Streak von gestern zählt
        assertEquals(4, engine.currentStreak(s, t(2026, 12, 1, 9)))
        s = s.on(Event.TagScanned(TAG), t(2026, 11, 28, 10)).state
        s = s.on(Event.BypassDetected, t(2026, 11, 28, 10, 30)).state
        assertEquals(2, engine.currentStreak(s, now))
        // Bypass ohne aktive Sperre zählt nicht
        assertEquals(base().stats, base().on(Event.BypassDetected).state.stats)
    }

    @Test fun `blocked attempts zaehlen`() {
        val s = base().on(Event.BlockedAttempt(IG)).state.on(Event.BlockedAttempt(IG)).state
        assertEquals(2, s.stats.blockedAttempts["2026-11-30"])
    }

    @Test fun `profil loeschen`() {
        val s = base()
        assertEquals(listOf(Effect.Error("Letztes Profil kann nicht gelöscht werden")), s.on(Event.DeleteProfile("default")).effects)
        val two = s.on(Event.UpsertProfile(Profile("w", "W"))).state
        val locked = two.on(Event.TagScanned(TAG)).state
        assertEquals(listOf(Effect.Error("Gesperrtes Profil kann nicht gelöscht werden")), locked.on(Event.DeleteProfile("default")).effects)
        assertEquals(1, two.on(Event.DeleteProfile("w")).state.profiles.size)
    }

    @Test fun `state serialisierung roundtrip`() {
        val s = base(limits = mapOf("a" to 5)).on(Event.TagScanned(TAG)).state
        assertEquals(s, EngineState.decode(s.encode()))
        // Vorwärtskompatibel: unbekannte Felder ignorieren
        val withExtra = s.encode().replaceFirst("{", "{\"zukunftsfeld\":1,")
        assertEquals(s, EngineState.decode(withExtra))
    }

    @Test fun `schedule validierung`() {
        org.junit.jupiter.api.assertThrows<IllegalArgumentException> { Schedule("x", setOf(8), 0, 1) }
        org.junit.jupiter.api.assertThrows<IllegalArgumentException> { Schedule("x", setOf(1), 0, 1440) }
    }

    @Test fun `waehrend Sperre nur verschaerfen`() {
        val locked = base(features = FeatureFlags(dailyLimits = true), limits = mapOf("x" to 30)).on(Event.TagScanned(TAG)).state
        val p = locked.profile("default")!!
        val err = listOf(Effect.Error(FocusEngine.LOCKED_EDIT))
        assertEquals(err, locked.on(Event.UpsertProfile(p.copy(blockedPackages = emptySet()))).effects)
        assertEquals(err, locked.on(Event.UpsertProfile(p.copy(dailyLimitsMinutes = mapOf("x" to 60)))).effects)
        assertEquals(err, locked.on(Event.UpsertProfile(p.copy(dailyLimitsMinutes = emptyMap()))).effects)
        assertEquals(err, locked.on(Event.UnpairTag(TAG)).effects)
        assertEquals(err, locked.on(Event.UpdateSettings(locked.settings.copy(emergencyUnlocksPerMonth = 99))).effects)
        // Verschärfen geht
        val more = locked.on(Event.UpsertProfile(p.copy(blockedPackages = p.blockedPackages + "com.tiktok", dailyLimitsMinutes = mapOf("x" to 10))))
        assertTrue(more.effects.isEmpty())
        assertTrue(engine.decide(more.state, "com.tiktok", now) is Decision.Block)
        // Entsperrt -> lockern erlaubt
        val unlocked = more.state.on(Event.TagScanned(TAG)).state
        assertTrue(unlocked.on(Event.UpsertProfile(p.copy(blockedPackages = emptySet()))).effects.isEmpty())
    }

    @Test fun `benachrichtigungs-stille`() {
        val off = base().on(Event.TagScanned(TAG)).state
        assertNull(engine.silenceUntil(off, IG, now)) // Feature aus
        val s = base(features = FeatureFlags(notificationSilence = true))
        assertNull(engine.silenceUntil(s, IG, now)) // nicht gesperrt
        val tagLocked = s.on(Event.TagScanned(TAG)).state
        assertEquals(now + FocusEngine.SILENCE_CHUNK_MS, engine.silenceUntil(tagLocked, IG, now))
        assertNull(engine.silenceUntil(tagLocked, "com.whatsapp", now)) // nicht in Sperrliste
        val timer = s.on(Event.StartTimer("default", 90)).state
        assertEquals(now + 90 * MIN, engine.silenceUntil(timer, IG, now))
        assertNull(engine.silenceUntil(timer, IG, now + 90 * MIN)) // abgelaufen
        val sched = base(features = FeatureFlags(notificationSilence = true), schedules = listOf(Schedule("n", (1..7).toSet(), 11 * 60, 13 * 60)))
        assertEquals(t(2026, 11, 30, 13), engine.silenceUntil(sched, IG, now))
        // Tageslimit stellt nichts zurück (App ist nicht "gesperrt", nur aufgebraucht)
        val lim = base(features = FeatureFlags(notificationSilence = true, dailyLimits = true), limits = mapOf(IG to 1))
            .on(Event.UsageTick(IG, 2 * MIN)).state
        assertNull(engine.silenceUntil(lim, IG, now))
    }

    @Test fun `fokuszeit heute inkl laufender sperre, ueber mitternacht zugeschnitten`() {
        // Sperre gestern 23:00 bis heute 01:00 -> zählt heute 60 min
        var s = base()
        s = s.on(Event.TagScanned(TAG), t(2026, 11, 29, 23)).state
        s = s.on(Event.TagScanned(TAG), t(2026, 11, 30, 1)).state
        assertEquals(60 * MIN, engine.focusMillisToday(s, now))
        // laufende Timer-Sperre seit 30 min
        s = s.on(Event.StartTimer("default", 90), now - 30 * MIN).state
        assertEquals(90 * MIN, engine.focusMillisToday(s, now))
        assertEquals(0, engine.blockedAttemptsToday(s, now))
        assertEquals(1, engine.blockedAttemptsToday(s.on(Event.BlockedAttempt(IG)).state, now))
    }

    @Test fun `wochenstatistik pro tag`() {
        var s = base()
        // So 29.11. 23:00 – Mo 30.11. 01:00 (2 h über Mitternacht), Mo 10:00–10:30
        s = s.on(Event.TagScanned(TAG), t(2026, 11, 29, 23)).state
        s = s.on(Event.TagScanned(TAG), t(2026, 11, 30, 1)).state
        s = s.on(Event.TagScanned(TAG), t(2026, 11, 30, 10)).state
        s = s.on(Event.TagScanned(TAG), t(2026, 11, 30, 10, 30)).state
        val week = engine.focusByDay(s, now)
        assertEquals(7, week.size)
        assertEquals(java.time.LocalDate.of(2026, 11, 30), week.last().first)
        assertEquals(java.time.LocalDate.of(2026, 11, 24), week.first().first)
        assertEquals(90 * MIN, week.last().second)        // 60 + 30 min heute
        assertEquals(60 * MIN, week[5].second)            // 60 min Sonntag
        assertEquals(0L, week[0].second)
        assertEquals(week.last().second, engine.focusMillisToday(s, now))
        // Zukunft zählt nicht: Tag nach "now" = 0
        assertEquals(0L, engine.focusMillisOn(s, java.time.LocalDate.of(2026, 12, 1), now))
    }

    @Test fun `stille pro app abschaltbar`() {
        var s = base(features = FeatureFlags(notificationSilence = true))
        s = s.on(Event.UpsertProfile(s.profile("default")!!.copy(
            blockedPackages = setOf(IG, "com.whatsapp"), notificationsAllowed = setOf("com.whatsapp")))).state
        val locked = s.on(Event.TagScanned(TAG)).state
        assertEquals(now + FocusEngine.SILENCE_CHUNK_MS, engine.silenceUntil(locked, IG, now))
        assertNull(engine.silenceUntil(locked, "com.whatsapp", now)) // Ausnahme: Benachrichtigungen kommen durch
        assertTrue(engine.decide(locked, "com.whatsapp", now) is Decision.Block) // App bleibt trotzdem gesperrt
        // Alte gespeicherte Zustände ohne das Feld: alles wie bisher
        val json = locked.encode()
        val stripped = Regex(",?\"notificationsAllowed\":\\[[^\\]]*\\]").replace(json, "")
        assertTrue(stripped != json && "notificationsAllowed" !in stripped)
        val legacy = EngineState.decode(stripped)
        assertEquals(now + FocusEngine.SILENCE_CHUNK_MS, engine.silenceUntil(legacy, "com.whatsapp", now))
    }

    @Test fun `zeitplan mit eigener app-auswahl`() {
        val YT = "com.google.android.youtube"; val GAME = "com.supercell.clashroyale"
        // Sperrliste: nur IG. Nacht-Zeitplan 22-7: YouTube + Spiel. Arbeit 9-17: Sperrliste.
        val night = Schedule("n", (1..7).toSet(), 22 * 60, 7 * 60, packages = setOf(YT, GAME))
        val work = Schedule("w", (1..5).toSet(), 9 * 60, 17 * 60)
        val s = base(schedules = listOf(night, work))
        val noon = t(2026, 11, 30, 12); val late = t(2026, 11, 30, 23)
        // Arbeit: Sperrliste
        assertTrue(engine.decide(s, IG, noon) is Decision.Block)
        assertEquals(Decision.Allow, engine.decide(s, YT, noon))
        // Nacht: nur eigene Auswahl
        assertEquals(Decision.Allow, engine.decide(s, IG, late))
        val yt = engine.decide(s, YT, late) as Decision.Block
        assertEquals(LockReason.SCHEDULE, yt.reason); assertEquals(t(2026, 12, 1, 7), yt.until)
        assertTrue(engine.decide(s, GAME, late) is Decision.Block)
        assertEquals(setOf(YT, GAME), engine.scheduledApps(s, s.profile("default")!!, late))
        // Tag-Sperre nutzt weiterhin die Sperrliste, nicht die Zeitplan-Auswahl
        val tag = s.on(Event.TagScanned(TAG), t(2026, 11, 30, 20)).state
        assertTrue(engine.decide(tag, IG, t(2026, 11, 30, 20)) is Decision.Block)
        assertEquals(Decision.Allow, engine.decide(tag, YT, t(2026, 11, 30, 20)))
        // Tag-Scan während Nacht-Zeitplan hebt das Fenster auf
        val released = s.on(Event.TagScanned(TAG), late).state
        assertEquals(Decision.Allow, engine.decide(released, YT, t(2026, 12, 1, 2)))
        // Stille folgt der Zeitplan-Auswahl
        val sil = s.copy(settings = s.settings.copy(features = s.settings.features.copy(notificationSilence = true)))
        assertEquals(t(2026, 12, 1, 7), engine.silenceUntil(sil, YT, late))
        assertNull(engine.silenceUntil(sil, IG, late))
    }

    @Test fun `alter zeitplan ohne app-auswahl bleibt kompatibel`() {
        val s = base(schedules = listOf(Schedule("a", (1..7).toSet(), 0, 0)))
        val decoded = EngineState.decode(s.encode().replace(",\"packages\":null", ""))
        assertEquals(null, decoded.profile("default")!!.schedules.single().packages)
        assertTrue(engine.decide(decoded, IG, now) is Decision.Block)
    }

    @Test fun `notfall kontingent pro woche (standard)`() {
        var s = base()
        assertEquals(EmergencyPeriod.WEEK, s.settings.emergencyPeriod)
        repeat(3) { s = s.on(Event.TagScanned(TAG)).state; s = s.on(Event.EmergencyUnlock).state }
        s = s.on(Event.TagScanned(TAG)).state
        assertEquals(listOf(Effect.EmergencyExhausted), s.on(Event.EmergencyUnlock).effects)
        // Mo 30.11. -> So 06.12. noch dieselbe Woche, Mo 07.12. 00:00 neue Woche
        assertEquals(0, engine.emergencyRemaining(s, t(2026, 12, 6, 23, 59)))
        assertEquals(3, engine.emergencyRemaining(s, t(2026, 12, 7, 0, 0)))
        // Jahreswechsel: ISO-Woche (Mo 28.12.2026 – So 03.01.2027 = 2026-W53)
        assertEquals(engine.emergencyRemaining(s, t(2026, 12, 28, 12)), engine.emergencyRemaining(s, LocalDateTime.of(2027, 1, 3, 12, 0).atZone(zone).toInstant().toEpochMilli()))
    }

    @Test fun `zeitraum wechseln waehrend sperre verboten`() {
        val locked = base().on(Event.TagScanned(TAG)).state
        assertEquals(listOf(Effect.Error(FocusEngine.LOCKED_EDIT)),
            locked.on(Event.UpdateSettings(locked.settings.copy(emergencyPeriod = EmergencyPeriod.MONTH))).effects)
        val free = base()
        assertTrue(free.on(Event.UpdateSettings(free.settings.copy(emergencyPeriod = EmergencyPeriod.MONTH))).effects.isEmpty())
    }

    @Test fun `alter speicherstand ohne zeitraum wird woechentlich`() {
        val json = base().encode()
        val stripped = Regex(",?\"emergencyPeriod\":\"[A-Z]+\"").replace(json, "")
        assertTrue("emergencyPeriod" !in stripped)
        assertEquals(EmergencyPeriod.WEEK, EngineState.decode(stripped).settings.emergencyPeriod)
    }
}

