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
        var s = base()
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

    @Test fun `graustufen nur waehrend sperre und mit feature`() {
        assertEquals(false, engine.shouldGrayscale(base().on(Event.TagScanned(TAG)).state, now))
        val s = base(features = FeatureFlags(grayscale = true))
        assertEquals(false, engine.shouldGrayscale(s, now))
        assertEquals(true, engine.shouldGrayscale(s.on(Event.TagScanned(TAG)).state, now))
        val timer = s.on(Event.StartTimer("default", 10)).state
        assertEquals(true, engine.shouldGrayscale(timer, now + 9 * MIN))
        assertEquals(false, engine.shouldGrayscale(timer, now + 10 * MIN))
    }

    @Test fun `minimal-modus sperrt alles ausser erlaubten`() {
        val f = FeatureFlags(minimalMode = true)
        var s = base(features = f)
        val p = s.profile("default")!!
        s = s.on(Event.UpsertProfile(p.copy(minimalMode = true, allowedPackages = setOf("com.google.android.apps.maps")))).state
        assertEquals(Decision.Allow, engine.decide(s, "com.tiktok", now)) // entsperrt: alles frei
        val locked = s.on(Event.TagScanned(TAG)).state
        assertTrue(engine.decide(locked, "com.tiktok", now) is Decision.Block)
        assertTrue(engine.decide(locked, IG, now) is Decision.Block)
        assertEquals(Decision.Allow, engine.decide(locked, "com.google.android.apps.maps", now))
        // Feature global aus -> Profil fällt auf normale Sperrliste zurück
        val featOff = s.copy(settings = s.settings.copy(features = FeatureFlags())).on(Event.TagScanned(TAG)).state
        assertEquals(Decision.Allow, engine.decide(featOff, "com.tiktok", now))
        assertTrue(engine.decide(featOff, IG, now) is Decision.Block)
    }

    @Test fun `minimal-modus nicht lockerbar waehrend sperre`() {
        var s = base(features = FeatureFlags(minimalMode = true))
        val p0 = s.profile("default")!!
        s = s.on(Event.UpsertProfile(p0.copy(minimalMode = true, allowedPackages = setOf("maps")))).state
        val locked = s.on(Event.TagScanned(TAG)).state
        val p = locked.profile("default")!!
        val err = listOf(Effect.Error(FocusEngine.LOCKED_EDIT))
        assertEquals(err, locked.on(Event.UpsertProfile(p.copy(minimalMode = false))).effects)
        assertEquals(err, locked.on(Event.UpsertProfile(p.copy(allowedPackages = setOf("maps", "com.tiktok")))).effects)
        assertEquals(err, locked.on(Event.UpdateSettings(locked.settings.copy(features = FeatureFlags()))).effects)
        // Weniger erlauben = verschärfen -> ok
        assertTrue(locked.on(Event.UpsertProfile(p.copy(allowedPackages = emptySet()))).effects.isEmpty())
        // Minimal-Modus einschalten während Sperre = verschärfen -> ok
        val normal = base().on(Event.TagScanned(TAG)).state
        assertTrue(normal.on(Event.UpsertProfile(normal.profile("default")!!.copy(minimalMode = true))).effects.isEmpty())
    }

    @Test fun `stille gilt auch im minimal-modus`() {
        var s = base(features = FeatureFlags(minimalMode = true, notificationSilence = true))
        s = s.on(Event.UpsertProfile(s.profile("default")!!.copy(minimalMode = true, allowedPackages = setOf("com.whatsapp")))).state
        val locked = s.on(Event.TagScanned(TAG)).state
        assertEquals(now + FocusEngine.SILENCE_CHUNK_MS, engine.silenceUntil(locked, "com.tiktok", now))
        assertNull(engine.silenceUntil(locked, "com.whatsapp", now))
    }
}
