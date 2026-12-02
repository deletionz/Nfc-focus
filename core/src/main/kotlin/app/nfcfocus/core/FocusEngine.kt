package app.nfcfocus.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

sealed interface Event {
    /** Tag wurde gelesen und (falls nötig) bereits verifiziert. */
    data class TagScanned(val tagId: String) : Event
    data class PairTag(val tagId: String, val serial: Long?, val label: String, val profileId: String) : Event
    data class UnpairTag(val tagId: String) : Event
    data class StartTimer(val profileId: String, val minutes: Int) : Event
    data object EmergencyUnlock : Event
    data object Tick : Event
    data class UsageTick(val pkg: String, val deltaMillis: Long) : Event
    data class PausePassed(val pkg: String) : Event
    data class BlockedAttempt(val pkg: String) : Event
    /** Schutzdienst war während aktiver Sperre deaktiviert. */
    data object BypassDetected : Event
    data class UpsertProfile(val profile: Profile) : Event
    data class DeleteProfile(val profileId: String) : Event
    data class UpdateSettings(val settings: Settings) : Event
}

sealed interface Effect {
    data class Locked(val profileId: String, val until: Long?) : Effect
    data class Unlocked(val profileIds: List<String>) : Effect
    data object TagNotPaired : Effect
    data object AlreadyLocked : Effect
    data class EmergencyUsed(val remaining: Int) : Effect
    data object EmergencyExhausted : Effect
    data object NothingLocked : Effect
    data class Error(val message: String) : Effect
}

data class Outcome(val state: EngineState, val effects: List<Effect> = emptyList())

enum class LockReason { TAG, TIMER, SCHEDULE, DAILY_LIMIT }

data class LockStatus(val reason: LockReason, val until: Long?)

sealed interface Decision {
    data object Allow : Decision
    data class Block(val profileId: String, val reason: LockReason, val until: Long?) : Decision
    data class Pause(val seconds: Int) : Decision
}

/**
 * Reine Zustandsmaschine: (State, Event, now) -> Outcome. Keine Android-Abhängigkeiten.
 */
class FocusEngine(private val zone: ZoneId = ZoneId.systemDefault()) {
    companion object {
        const val LOCKED_EDIT = "Während einer Sperre kann der Schutz nicht gelockert werden"
        const val SILENCE_CHUNK_MS = 10 * 60_000L
    }

    fun reduce(state: EngineState, event: Event, now: Long): Outcome {
        val s = rollOver(state, now)
        return when (event) {
            is Event.TagScanned -> onTag(s, event.tagId, now)
            is Event.PairTag -> onPair(s, event, now)
            is Event.UnpairTag -> if (s.profiles.any { event.tagId in it.tagIds && isEffectivelyLocked(s, it, now) })
                Outcome(s, listOf(Effect.Error(LOCKED_EDIT))) else Outcome(s.copy(
                tags = s.tags.filterNot { it.id == event.tagId },
                profiles = s.profiles.map { it.copy(tagIds = it.tagIds - event.tagId) },
            ))
            is Event.StartTimer -> onTimer(s, event, now)
            Event.EmergencyUnlock -> onEmergency(s, now)
            Event.Tick -> expireTimers(s, now)
            is Event.UsageTick -> {
                if (event.deltaMillis <= 0) Outcome(s) else {
                    val m = s.usage.millis
                    Outcome(s.copy(usage = s.usage.copy(millis = m + (event.pkg to (m[event.pkg] ?: 0) + event.deltaMillis))))
                }
            }
            is Event.PausePassed -> Outcome(s.copy(
                pausePassedUntil = s.pausePassedUntil + (event.pkg to now + s.settings.mindfulPauseGraceMinutes * 60_000L)
            ))
            is Event.BlockedAttempt -> {
                val d = date(now)
                val ba = s.stats.blockedAttempts
                Outcome(s.copy(stats = s.stats.copy(blockedAttempts = ba + (d to (ba[d] ?: 0) + 1))))
            }
            Event.BypassDetected -> {
                val anyLocked = s.profiles.any { lockStatus(s, it, now) != null }
                if (!anyLocked) Outcome(s)
                else Outcome(s.copy(stats = s.stats.copy(bypassDays = s.stats.bypassDays + date(now))))
            }
            is Event.UpsertProfile -> {
                val old = s.profile(event.profile.id)
                if (old != null && isEffectivelyLocked(s, old, now) && loosens(old, event.profile)) {
                    return Outcome(s, listOf(Effect.Error(LOCKED_EDIT)))
                }
                val exists = old != null
                Outcome(s.copy(profiles = if (exists) s.profiles.map { if (it.id == event.profile.id) event.profile else it }
                else s.profiles + event.profile))
            }
            is Event.DeleteProfile -> {
                if (s.profiles.size <= 1) Outcome(s, listOf(Effect.Error("Letztes Profil kann nicht gelöscht werden")))
                else if (lockStatus(s, s.profile(event.profileId) ?: return Outcome(s), now) != null)
                    Outcome(s, listOf(Effect.Error("Gesperrtes Profil kann nicht gelöscht werden")))
                else Outcome(s.copy(profiles = s.profiles.filterNot { it.id == event.profileId }, runtime = s.runtime - event.profileId))
            }
            is Event.UpdateSettings -> {
                val anyLocked = s.profiles.any { isEffectivelyLocked(s, it, now) }
                if (anyLocked && loosens(s.settings, event.settings)) Outcome(s, listOf(Effect.Error(LOCKED_EDIT)))
                else Outcome(s.copy(settings = event.settings))
            }
        }
    }

    // ---------------- Abfragen ----------------

    fun lockStatus(state: EngineState, profile: Profile, now: Long): LockStatus? {
        val rt = state.runtimeOf(profile.id)
        rt.manualLock?.let { ml ->
            if (ml.until == null || ml.until > now) {
                return LockStatus(if (ml.source == LockSource.TAG) LockReason.TAG else LockReason.TIMER, ml.until)
            }
        }
        if (state.settings.features.schedules) {
            val window = activeWindow(profile, now)
            if (window != null && (rt.scheduleReleasedUntil == null || rt.scheduleReleasedUntil <= now)) {
                return LockStatus(LockReason.SCHEDULE, window.second)
            }
        }
        return null
    }

    fun decide(state: EngineState, pkg: String, now: Long): Decision {
        val s = rollOver(state, now)
        for (p in s.profiles) {
            lockFor(s, p, pkg, now)?.let { return Decision.Block(p.id, it.reason, it.until) }
        }
        if (s.settings.features.dailyLimits) {
            val used = s.usage.millis[pkg] ?: 0
            for (p in s.profiles) {
                val limit = p.dailyLimitsMinutes[pkg] ?: continue
                if (s.runtimeOf(p.id).limitsReleasedOn == s.usage.date) continue
                if (used >= limit * 60_000L) return Decision.Block(p.id, LockReason.DAILY_LIMIT, endOfDay(now))
            }
        }
        if (s.settings.features.mindfulPause && s.profiles.any { pkg in it.mindfulPausePackages }) {
            val passed = s.pausePassedUntil[pkg]
            if (passed == null || passed <= now) return Decision.Pause(s.settings.mindfulPauseSeconds)
        }
        return Decision.Allow
    }

    /**
     * Benachrichtigungs-Stille: bis wann eine Benachrichtigung von [pkg] zurückgestellt werden soll, oder null.
     * Bei Sperren ohne bekanntes Ende (Tag) in Häppchen von [SILENCE_CHUNK_MS] – danach wird neu entschieden,
     * so kommen Benachrichtigungen nach dem Entsperren zeitnah zurück. Gelöscht wird nie etwas.
     */
    fun silenceUntil(state: EngineState, pkg: String, now: Long): Long? {
        if (!state.settings.features.notificationSilence) return null
        var until: Long? = null
        for (p in state.profiles) {
            if (pkg in p.notificationsAllowed) continue
            val st = lockFor(state, p, pkg, now) ?: continue
            val end = st.until ?: (now + SILENCE_CHUNK_MS)
            until = maxOf(until ?: end, end)
        }
        return until?.takeIf { it > now }
    }

    /** Fokuszeit an einem Tag (abgeschlossene + laufende Sperren, auf den Tag zugeschnitten). */
    fun focusMillisOn(state: EngineState, day: LocalDate, now: Long): Long {
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = minOf(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
        if (dayEnd <= dayStart) return 0
        fun clip(start: Long, end: Long) = (minOf(end, dayEnd) - maxOf(start, dayStart)).coerceAtLeast(0)
        val done = state.stats.sessions.sumOf { clip(it.start, it.end) }
        val running = state.runtime.values.mapNotNull { it.manualLock }
            .sumOf { clip(it.startedAt, it.until?.coerceAtMost(now) ?: now) }
        return done + running
    }

    fun focusMillisToday(state: EngineState, now: Long): Long =
        focusMillisOn(state, Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), now)

    /** Fokuszeit der letzten [days] Tage, ältester zuerst, heute zuletzt. */
    fun focusByDay(state: EngineState, now: Long, days: Int = 7): List<Pair<LocalDate, Long>> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return (days - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { it to focusMillisOn(state, it, now) } }
    }

    fun blockedAttemptsToday(state: EngineState, now: Long): Int = state.stats.blockedAttempts[date(now)] ?: 0

    fun emergencyRemaining(state: EngineState, now: Long): Int {
        val used = if (state.emergency.month == periodKey(state, now)) state.emergency.used else 0
        return (state.settings.emergencyUnlocksPerMonth - used).coerceAtLeast(0)
    }

    fun currentStreak(state: EngineState, now: Long): Int {
        val sessionDays = state.stats.sessions
            .filter { it.end - it.start >= 60_000 }
            .map { date(it.start) }.toSet()
        var day = LocalDate.parse(date(now))
        if (day.toString() !in sessionDays) day = day.minusDays(1)
        var streak = 0
        while (day.toString() in sessionDays && day.toString() !in state.stats.bypassDays) {
            streak++; day = day.minusDays(1)
        }
        return streak
    }

    /** Aktuelles Zeitplan-Fenster (start, end) in epoch ms oder null. */
    fun activeWindow(profile: Profile, now: Long): Pair<Long, Long>? =
        activeSchedules(profile, now).maxByOrNull { it.end }?.let { it.start to it.end }

    data class ActiveSchedule(val schedule: Schedule, val start: Long, val end: Long)

    /** Alle gerade laufenden Zeitplan-Fenster eines Profils (Wanduhr-basiert, DST-sicher). */
    fun activeSchedules(profile: Profile, now: Long): List<ActiveSchedule> {
        val zdt = Instant.ofEpochMilli(now).atZone(zone)
        val out = mutableListOf<ActiveSchedule>()
        for (sch in profile.schedules) {
            if (!sch.enabled) continue
            // Fenster, das heute oder gestern begonnen hat
            for (offset in 0L..1L) {
                val startDay = zdt.toLocalDate().minusDays(offset)
                if (startDay.dayOfWeek.value !in sch.days) continue
                val endDay = if (sch.endMinute <= sch.startMinute) startDay.plusDays(1) else startDay
                val st = startDay.atTime(sch.startMinute / 60, sch.startMinute % 60).atZone(zone).toInstant().toEpochMilli()
                val en = endDay.atTime(sch.endMinute / 60, sch.endMinute % 60).atZone(zone).toInstant().toEpochMilli()
                if (now in st until en) out += ActiveSchedule(sch, st, en)
            }
        }
        return out
    }

    /** Sperre, die konkret für [pkg] gilt: Tag/Timer nutzen die Sperrliste, Zeitpläne ggf. ihre eigene Auswahl. */
    fun lockFor(state: EngineState, p: Profile, pkg: String, now: Long): LockStatus? {
        val rt = state.runtimeOf(p.id)
        rt.manualLock?.let { ml ->
            if ((ml.until == null || ml.until > now) && pkg in p.blockedPackages) {
                return LockStatus(if (ml.source == LockSource.TAG) LockReason.TAG else LockReason.TIMER, ml.until)
            }
        }
        if (state.settings.features.schedules && (rt.scheduleReleasedUntil == null || rt.scheduleReleasedUntil <= now)) {
            val end = activeSchedules(p, now).filter { pkg in (it.schedule.packages ?: p.blockedPackages) }.maxOfOrNull { it.end }
            if (end != null) return LockStatus(LockReason.SCHEDULE, end)
        }
        return null
    }

    /** Apps, die gerade durch Zeitpläne gesperrt sind (für Anzeige). */
    fun scheduledApps(state: EngineState, p: Profile, now: Long): Set<String> =
        activeSchedules(p, now).flatMap { it.schedule.packages ?: p.blockedPackages }.toSet()

    /** Würde die Änderung den Schutz abschwächen? Während einer Sperre nur Verschärfungen erlaubt. */
    private fun loosens(old: Profile, new: Profile): Boolean =
        !new.blockedPackages.containsAll(old.blockedPackages) ||
            !new.blockedDomains.containsAll(old.blockedDomains) ||
            !new.schedules.containsAll(old.schedules.filter { it.enabled }) ||
            old.dailyLimitsMinutes.any { (pkg, lim) -> (new.dailyLimitsMinutes[pkg] ?: Int.MAX_VALUE) > lim } ||
            !new.tagIds.containsAll(old.tagIds)

    private fun loosens(old: Settings, new: Settings): Boolean {
        val of = old.features; val nf = new.features
        return new.emergencyUnlocksPerMonth > old.emergencyUnlocksPerMonth ||
            new.emergencyPeriod != old.emergencyPeriod || // Wechsel setzt Zähler zurück
            (of.schedules && !nf.schedules) || (of.dailyLimits && !nf.dailyLimits) ||
            (old.requireSignedTags && !new.requireSignedTags)
    }

    // ---------------- Handler ----------------

    private fun onTag(s: EngineState, tagId: String, now: Long): Outcome {
        val profiles = s.profiles.filter { tagId in it.tagIds }
        if (profiles.isEmpty()) return Outcome(s, listOf(Effect.TagNotPaired))
        val lockedOnes = profiles.filter { isEffectivelyLocked(s, it, now) }
        return if (lockedOnes.isNotEmpty()) {
            unlock(s, lockedOnes.map { it.id }, now, "tag")
        } else {
            val p = profiles.first()
            val rt = s.runtimeOf(p.id).copy(manualLock = ManualLock(now, null, LockSource.TAG))
            Outcome(s.copy(runtime = s.runtime + (p.id to rt)), listOf(Effect.Locked(p.id, null)))
        }
    }

    private fun isEffectivelyLocked(s: EngineState, p: Profile, now: Long): Boolean {
        if (lockStatus(s, p, now) != null) return true
        if (!s.settings.features.dailyLimits) return false
        if (s.runtimeOf(p.id).limitsReleasedOn == s.usage.date) return false
        return p.dailyLimitsMinutes.any { (pkg, lim) -> (s.usage.millis[pkg] ?: 0) >= lim * 60_000L }
    }

    private fun unlock(s: EngineState, ids: List<String>, now: Long, via: String): Outcome {
        var runtime = s.runtime
        var sessions = s.stats.sessions
        for (id in ids) {
            val p = s.profile(id) ?: continue
            val rt = s.runtimeOf(id)
            rt.manualLock?.let { ml ->
                val end = ml.until?.coerceAtMost(now) ?: now
                sessions = sessions + LockSession(id, ml.startedAt, end, "${ml.source.name.lowercase()}->$via")
            }
            val window = activeWindow(p, now)
            runtime = runtime + (id to rt.copy(
                manualLock = null,
                scheduleReleasedUntil = window?.second ?: rt.scheduleReleasedUntil,
                limitsReleasedOn = s.usage.date,
            ))
        }
        val stats = s.stats.copy(sessions = sessions.takeLast(Stats.MAX_SESSIONS))
        return Outcome(s.copy(runtime = runtime, stats = stats), listOf(Effect.Unlocked(ids)))
    }

    private fun onPair(s: EngineState, e: Event.PairTag, now: Long): Outcome {
        if (s.profile(e.profileId) == null) return Outcome(s, listOf(Effect.Error("Profil existiert nicht")))
        val tags = s.tags.filterNot { it.id == e.tagId } + PairedTag(e.tagId, e.serial, e.label, now)
        // Ein Tag gehört genau einem Profil
        val profiles = s.profiles.map {
            if (it.id == e.profileId) it.copy(tagIds = it.tagIds + e.tagId) else it.copy(tagIds = it.tagIds - e.tagId)
        }
        return Outcome(s.copy(tags = tags, profiles = profiles))
    }

    private fun onTimer(s: EngineState, e: Event.StartTimer, now: Long): Outcome {
        if (e.minutes <= 0) return Outcome(s, listOf(Effect.Error("Dauer muss > 0 sein")))
        if (s.profile(e.profileId) == null) return Outcome(s, listOf(Effect.Error("Profil existiert nicht")))
        val rt = s.runtimeOf(e.profileId)
        val current = rt.manualLock
        if (current != null && (current.until == null || current.until > now)) {
            // Timer darf eine laufende Sperre nur verlängern, nie verkürzen
            if (current.until == null) return Outcome(s, listOf(Effect.AlreadyLocked))
            val until = maxOf(current.until, now + e.minutes * 60_000L)
            val nrt = rt.copy(manualLock = current.copy(until = until))
            return Outcome(s.copy(runtime = s.runtime + (e.profileId to nrt)), listOf(Effect.Locked(e.profileId, until)))
        }
        val until = now + e.minutes * 60_000L
        val nrt = rt.copy(manualLock = ManualLock(now, until, LockSource.TIMER))
        return Outcome(s.copy(runtime = s.runtime + (e.profileId to nrt)), listOf(Effect.Locked(e.profileId, until)))
    }

    private fun onEmergency(s: EngineState, now: Long): Outcome {
        val locked = s.profiles.filter { isEffectivelyLocked(s, it, now) }.map { it.id }
        if (locked.isEmpty()) return Outcome(s, listOf(Effect.NothingLocked))
        val remaining = emergencyRemaining(s, now)
        if (remaining <= 0) return Outcome(s, listOf(Effect.EmergencyExhausted))
        val m = periodKey(s, now)
        val used = if (s.emergency.month == m) s.emergency.used + 1 else 1
        val unlocked = unlock(s, locked, now, "emergency")
        val st = unlocked.state.copy(
            emergency = EmergencyLedger(m, used),
            stats = unlocked.state.stats.copy(emergencyUnlocksTotal = unlocked.state.stats.emergencyUnlocksTotal + 1),
        )
        return Outcome(st, unlocked.effects + Effect.EmergencyUsed(remaining - 1))
    }

    private fun expireTimers(s: EngineState, now: Long): Outcome {
        var runtime = s.runtime
        var sessions = s.stats.sessions
        val expired = mutableListOf<String>()
        for ((id, rt) in s.runtime) {
            val ml = rt.manualLock ?: continue
            if (ml.until != null && ml.until <= now) {
                sessions = sessions + LockSession(id, ml.startedAt, ml.until, "${ml.source.name.lowercase()}->expired")
                runtime = runtime + (id to rt.copy(manualLock = null))
                expired += id
            }
        }
        if (expired.isEmpty()) return Outcome(s)
        return Outcome(
            s.copy(runtime = runtime, stats = s.stats.copy(sessions = sessions.takeLast(Stats.MAX_SESSIONS))),
            listOf(Effect.Unlocked(expired)),
        )
    }

    /** Tageswechsel: Nutzungszähler zurücksetzen, alte Pausen-Pässe entfernen. */
    private fun rollOver(s: EngineState, now: Long): EngineState {
        val d = date(now)
        val usage = if (s.usage.date == d) s.usage else UsageDay(d)
        val passes = s.pausePassedUntil.filterValues { it > now }
        return if (usage === s.usage && passes.size == s.pausePassedUntil.size) s
        else s.copy(usage = usage, pausePassedUntil = passes)
    }

    private fun date(now: Long) = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString()
    /** Schlüssel des laufenden Notfall-Zeitraums: ISO-Woche (Montag 0 Uhr) oder Kalendermonat. */
    private fun periodKey(state: EngineState, now: Long): String {
        val d = Instant.ofEpochMilli(now).atZone(zone)
        return when (state.settings.emergencyPeriod) {
            EmergencyPeriod.WEEK -> "%d-W%02d".format(d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR),
                d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR))
            EmergencyPeriod.MONTH -> d.format(DateTimeFormatter.ofPattern("yyyy-MM"))
        }
    }
    private fun endOfDay(now: Long): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}
