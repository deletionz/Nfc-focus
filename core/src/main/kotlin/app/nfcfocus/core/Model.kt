package app.nfcfocus.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Vom Kunden frei schaltbare Features. Alles optional. */
@Serializable
data class FeatureFlags(
    val multipleProfiles: Boolean = false,
    val schedules: Boolean = true,
    val timerLock: Boolean = true,
    val dailyLimits: Boolean = false,
    val stats: Boolean = true,
    val mindfulPause: Boolean = false,
    val notificationSilence: Boolean = false,
)

@Serializable
enum class EmergencyPeriod(val label: String, val current: String) {
    WEEK("Woche", "diese Woche"),
    MONTH("Monat", "diesen Monat"),
}

@Serializable
data class Settings(
    /** Anzahl Notfall-Entsperrungen pro [emergencyPeriod] (Feldname aus Kompatibilitätsgründen beibehalten). */
    val emergencyUnlocksPerMonth: Int = 3,
    val emergencyPeriod: EmergencyPeriod = EmergencyPeriod.WEEK,
    /** false = beliebige NFC-Tags koppelbar (Feature-Flag für spätere Monetarisierung). */
    val requireSignedTags: Boolean = true,
    val mindfulPauseSeconds: Int = 10,
    /** Wie lange eine bestandene Achtsamkeits-Pause gilt. */
    val mindfulPauseGraceMinutes: Int = 5,
    val features: FeatureFlags = FeatureFlags(),
    /** Geführte Ersteinrichtung abgeschlossen oder übersprungen. */
    val onboardingDone: Boolean = false,
)

/**
 * Zeitfenster. Tage: 1=Mo..7=So (ISO). [startMinute] > [endMinute] = über Mitternacht,
 * gilt dann ab dem Starttag. startMinute == endMinute = ganzer Tag.
 */
@Serializable
data class Schedule(
    val id: String,
    val days: Set<Int>,
    val startMinute: Int,
    val endMinute: Int,
    val enabled: Boolean = true,
    /** Eigene App-Auswahl für diesen Zeitplan; null = Sperrliste des Profils. */
    val packages: Set<String>? = null,
) {
    init {
        require(days.all { it in 1..7 }) { "Tage müssen 1..7 sein" }
        require(startMinute in 0 until 1440 && endMinute in 0 until 1440) { "Minuten 0..1439" }
    }
}

@Serializable
data class Profile(
    val id: String,
    val name: String,
    val blockedPackages: Set<String> = emptySet(),
    val blockedDomains: Set<String> = emptySet(),
    val schedules: List<Schedule> = emptyList(),
    /** Paket -> Minuten pro Tag. */
    val dailyLimitsMinutes: Map<String, Int> = emptyMap(),
    val mindfulPausePackages: Set<String> = emptySet(),
    /** Gekoppelte Tags (UID hex), die dieses Profil toggeln. */
    val tagIds: Set<String> = emptySet(),
    /** Gesperrte Apps, deren Benachrichtigungen trotz Sperre durchkommen (Ausnahmen der Benachrichtigungs-Stille). */
    val notificationsAllowed: Set<String> = emptySet(),
)

@Serializable
enum class LockSource { TAG, TIMER }

@Serializable
data class ManualLock(val startedAt: Long, val until: Long? = null, val source: LockSource)

@Serializable
data class ProfileRuntime(
    val manualLock: ManualLock? = null,
    /** Zeitplan-Sperre per Tag aufgehoben bis (epoch ms). */
    val scheduleReleasedUntil: Long? = null,
    /** Tageslimits per Tag aufgehoben für diesen Tag (ISO-Datum). */
    val limitsReleasedOn: String? = null,
)

@Serializable
data class PairedTag(val id: String, val serial: Long?, val label: String, val pairedAt: Long)

@Serializable
data class LockSession(val profileId: String, val start: Long, val end: Long, val source: String)

@Serializable
data class Stats(
    val sessions: List<LockSession> = emptyList(),
    /** ISO-Datum -> abgewehrte Öffnungsversuche. */
    val blockedAttempts: Map<String, Int> = emptyMap(),
    /** Tage, an denen der Schutz während einer Sperre umgangen wurde (Streak-Bruch). */
    val bypassDays: Set<String> = emptySet(),
    val emergencyUnlocksTotal: Int = 0,
) {
    companion object { const val MAX_SESSIONS = 1000 }
}

@Serializable
data class EmergencyLedger(val month: String = "", val used: Int = 0)

@Serializable
data class UsageDay(val date: String = "", val millis: Map<String, Long> = emptyMap())

@Serializable
data class EngineState(
    val profiles: List<Profile> = listOf(Profile(id = DEFAULT_PROFILE_ID, name = "Fokus")),
    val tags: List<PairedTag> = emptyList(),
    val settings: Settings = Settings(),
    val runtime: Map<String, ProfileRuntime> = emptyMap(),
    val usage: UsageDay = UsageDay(),
    val emergency: EmergencyLedger = EmergencyLedger(),
    /** Paket -> gültig bis (epoch ms) nach bestandener Achtsamkeits-Pause. */
    val pausePassedUntil: Map<String, Long> = emptyMap(),
    val stats: Stats = Stats(),
) {
    fun runtimeOf(profileId: String) = runtime[profileId] ?: ProfileRuntime()
    fun profile(id: String) = profiles.firstOrNull { it.id == id }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val DEFAULT_PROFILE_ID = "default"
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(s: String): EngineState = json.decodeFromString(serializer(), s)
    }
}
