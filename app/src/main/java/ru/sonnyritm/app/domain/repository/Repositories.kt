package ru.sonnyritm.app.domain.repository

import kotlinx.coroutines.flow.Flow
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepStats
import ru.sonnyritm.app.domain.model.Wellbeing
import java.time.Instant
import java.time.LocalDate

interface SleepRepository {
    fun observeNights(): Flow<List<SleepNight>>
    fun observeLastNight(): Flow<SleepNight?>
    suspend fun getLastNight(): SleepNight?
    suspend fun getNight(date: LocalDate): SleepNight?
    suspend fun getAllNights(): List<SleepNight>
    suspend fun saveNight(night: SleepNight): Long
    suspend fun deleteNight(id: Long)
    suspend fun updateNight(night: SleepNight)
    suspend fun calculateStats(from: LocalDate, to: LocalDate): SleepStats
}

interface AlarmRepository {
    fun observeAlarms(): Flow<List<Alarm>>
    suspend fun getAlarms(): List<Alarm>
    suspend fun getAlarm(id: Long): Alarm?
    /** Returns the stored alarm, including the schedule revision assigned to it. */
    suspend fun saveAlarm(alarm: Alarm): Alarm
    suspend fun deleteAlarm(id: Long)
    /** User-initiated toggle: bumps the revision only when the state changes. */
    suspend fun setEnabledByUser(id: Long, enabled: Boolean): Alarm?
    /** Internal one-shot disable after a successful fire; keeps snooze valid. */
    suspend fun disableAfterOneShotTrigger(id: Long, revision: Long, triggerAt: Instant): Boolean
    /** Atomic claim of one scheduled occurrence; true only for the first receiver. */
    suspend fun claimTrigger(id: Long, revision: Long, triggerAt: Instant): Boolean
    suspend fun markTriggered(id: Long, at: Instant)
}

/**
 * Durable lifecycle of one alarm occurrence. It is intentionally independent
 * of the ringing service: the service may never start, may be killed, or may be
 * replaced by a newer request, while the journal keeps the truth.
 */
interface AlarmFireJournalRepository {
    /** Best-effort record that an occurrence was handed to AlarmManager. */
    suspend fun recordScheduled(event: ru.sonnyritm.app.core.alarm.AlarmFireEvent)

    /** Inserts the event unless it already exists; returns the stored record. */
    suspend fun begin(event: ru.sonnyritm.app.core.alarm.AlarmFireEvent): ru.sonnyritm.app.core.alarm.AlarmFireEvent

    suspend fun get(eventKey: String): ru.sonnyritm.app.core.alarm.AlarmFireEvent?

    suspend fun markClaimed(eventKey: String, state: ru.sonnyritm.app.core.alarm.AlarmFireState): ru.sonnyritm.app.core.alarm.AlarmFireEvent?

    suspend fun beginAttempt(eventKey: String, state: ru.sonnyritm.app.core.alarm.AlarmFireState): ru.sonnyritm.app.core.alarm.AlarmFireEvent?

    suspend fun transition(
        eventKey: String,
        state: ru.sonnyritm.app.core.alarm.AlarmFireState,
        error: String? = null,
        force: Boolean = false,
        attempts: Int? = null,
    ): ru.sonnyritm.app.core.alarm.AlarmFireEvent?

    suspend fun unfinished(): List<ru.sonnyritm.app.core.alarm.AlarmFireEvent>

    suspend fun ringingBefore(before: Instant): List<ru.sonnyritm.app.core.alarm.AlarmFireEvent>

    suspend fun recent(limit: Int = 20): List<ru.sonnyritm.app.core.alarm.AlarmFireEvent>

    suspend fun prune(keep: Int = 80)
}

interface WellbeingRepository {
    fun observeAll(): Flow<List<Wellbeing>>
    suspend fun get(date: LocalDate): Wellbeing?
    suspend fun save(wellbeing: Wellbeing)
}

interface SettingsRepository {
    val settings: Flow<ru.sonnyritm.app.domain.model.UserSettings>
    suspend fun update(transform: (ru.sonnyritm.app.domain.model.UserSettings) -> ru.sonnyritm.app.domain.model.UserSettings)
}

interface HealthConnectRepository {
    suspend fun availability(): ru.sonnyritm.app.domain.model.HealthAvailability
    /** True only when Health Connect is available AND the sleep read permission is granted. */
    suspend fun sleepPermissionGranted(): Boolean
    suspend fun importLastNight(
        now: Instant = Instant.now(),
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): ru.sonnyritm.app.domain.model.HealthImportOutcome
}
