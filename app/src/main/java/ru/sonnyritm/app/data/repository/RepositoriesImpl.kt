package ru.sonnyritm.app.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ru.sonnyritm.app.core.alarm.AlarmFireEvent
import ru.sonnyritm.app.core.alarm.AlarmFireState
import ru.sonnyritm.app.data.local.AlarmDao
import ru.sonnyritm.app.data.local.AlarmFireEventDao
import ru.sonnyritm.app.data.local.AlarmFireEventEntity
import ru.sonnyritm.app.data.local.SleepDao
import ru.sonnyritm.app.data.local.WellbeingDao
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepStats
import ru.sonnyritm.app.domain.model.Wellbeing
import ru.sonnyritm.app.domain.repository.AlarmFireJournalRepository
import ru.sonnyritm.app.domain.repository.AlarmRepository
import ru.sonnyritm.app.domain.repository.SleepRepository
import ru.sonnyritm.app.domain.repository.WellbeingRepository
import ru.sonnyritm.app.domain.usecase.SleepAnalytics
import java.time.Instant
import java.time.LocalDate

class SleepRepositoryImpl(
    private val sleepDao: SleepDao,
    private val wellbeingDao: WellbeingDao,
) : SleepRepository {
    override fun observeNights(): Flow<List<SleepNight>> =
        sleepDao.observeNights().map { list -> list.map { it.toDomain() } }

    override fun observeLastNight(): Flow<SleepNight?> =
        sleepDao.observeLastNight().map { it?.toDomain() }

    override suspend fun getLastNight(): SleepNight? = sleepDao.getLastNight()?.toDomain()

    override suspend fun getNight(date: LocalDate): SleepNight? =
        sleepDao.getNight(date.toString())?.toDomain()

    override suspend fun getAllNights(): List<SleepNight> =
        sleepDao.getAllNights().map { it.toDomain() }

    override suspend fun saveNight(night: SleepNight): Long =
        sleepDao.saveNight(night.toEntity(), night.intervals.map { it.toEntity(0) })

    override suspend fun deleteNight(id: Long) = sleepDao.deleteNight(id)

    override suspend fun updateNight(night: SleepNight) =
        sleepDao.saveEditedNight(night.toEntity(), night.intervals.map { it.toEntity(night.id) })

    override suspend fun calculateStats(from: LocalDate, to: LocalDate): SleepStats {
        val nights = sleepDao.getNights(from.toString(), to.toString()).map { it.toDomain() }
        val wellbeing = wellbeingDao.getBetween(from.toString(), to.toString()).map { it.toDomain() }
        return SleepAnalytics.stats(nights, wellbeing, from, to)
    }
}

class AlarmRepositoryImpl(private val dao: AlarmDao) : AlarmRepository {
    override fun observeAlarms(): Flow<List<Alarm>> = dao.observeAlarms().map { list -> list.map { it.toDomain() } }
    override suspend fun getAlarms(): List<Alarm> = dao.getAll().map { it.toDomain() }
    override suspend fun getAlarm(id: Long): Alarm? = dao.getById(id)?.toDomain()
    override suspend fun saveAlarm(alarm: Alarm): Alarm {
        val entity = alarm.toEntity()
        // Any edit of a stored alarm starts a new schedule generation; alarm
        // events created for the previous generation must be ignored later.
        // The caller gets the stored record back, so scheduling can never use a
        // stale revision copy from the UI.
        val withRevision = if (entity.id != 0L) {
            val existing = dao.getById(entity.id)
            if (existing != null) entity.copy(scheduleRevision = existing.scheduleRevision + 1) else entity
        } else {
            entity.copy(scheduleRevision = 0)
        }
        val id = dao.insert(withRevision)
        return withRevision.copy(id = id).toDomain()
    }

    override suspend fun deleteAlarm(id: Long) = dao.delete(id)

    override suspend fun setEnabledByUser(id: Long, enabled: Boolean): Alarm? {
        dao.setEnabledByUser(id, enabled)
        return dao.getById(id)?.toDomain()
    }

    override suspend fun disableAfterOneShotTrigger(id: Long, revision: Long, triggerAt: Instant): Boolean =
        dao.disableAfterOneShotTrigger(id, revision, triggerAt.toEpochMilli()) > 0

    override suspend fun claimTrigger(id: Long, revision: Long, triggerAt: Instant): Boolean =
        dao.claimTrigger(id, revision, triggerAt.toEpochMilli()) > 0

    override suspend fun markTriggered(id: Long, at: Instant) = dao.markTriggered(id, at.toEpochMilli())
}

class AlarmFireJournalRepositoryImpl(
    private val dao: AlarmFireEventDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : AlarmFireJournalRepository {
    override suspend fun recordScheduled(event: AlarmFireEvent) {
        // A scheduling attempt is only a token: never overwrite a row that has
        // already progressed to delivery or playback.
        dao.insertIfAbsent(event.toEntity())
    }

    override suspend fun begin(event: AlarmFireEvent): AlarmFireEvent {
        dao.insertIfAbsent(event.toEntity())
        return dao.get(event.eventKey)?.toDomain() ?: event
    }

    override suspend fun get(eventKey: String): AlarmFireEvent? = dao.get(eventKey)?.toDomain()

    override suspend fun markClaimed(eventKey: String, state: AlarmFireState): AlarmFireEvent? {
        dao.markClaimed(eventKey, state.name, clock())
        return dao.get(eventKey)?.toDomain()
    }

    override suspend fun beginAttempt(eventKey: String, state: AlarmFireState): AlarmFireEvent? {
        val now = clock()
        // First update the state and increment attempt count
        val updated = dao.markAttempt(eventKey, state.name, now)
        if (updated > 0) {
            // Then get the updated entity
            return dao.getAfterUpdate(eventKey)?.toDomain()
        }
        return null
    }

    override suspend fun transition(
        eventKey: String,
        state: AlarmFireState,
        error: String?,
        force: Boolean,
        attempts: Int?,
    ): AlarmFireEvent? {
        val now = clock()
        if (force) {
            dao.forceTransition(eventKey, state.name, error, now, attempts)
        } else {
            dao.transition(eventKey, state.name, error, now, attempts)
        }
        return dao.get(eventKey)?.toDomain()
    }

    override suspend fun unfinished(): List<AlarmFireEvent> = dao.unfinished().map { it.toDomain() }

    override suspend fun ringingBefore(before: Instant): List<AlarmFireEvent> =
        dao.ringingBefore(before.toEpochMilli()).map { it.toDomain() }

    override suspend fun recent(limit: Int): List<AlarmFireEvent> =
        dao.recent(limit).map { it.toDomain() }

    override suspend fun prune(keep: Int) = dao.prune(keep)
}

private fun AlarmFireEvent.toEntity(): AlarmFireEventEntity = AlarmFireEventEntity(
    eventKey = eventKey,
    alarmId = alarmId,
    scheduleRevision = scheduleRevision,
    triggerAt = triggerAt,
    startFull = startFull,
    state = state.name,
    attempts = attempts,
    claimed = claimed,
    lastError = lastError,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun AlarmFireEventEntity.toDomain(): AlarmFireEvent = AlarmFireEvent(
    eventKey = eventKey,
    alarmId = alarmId,
    scheduleRevision = scheduleRevision,
    triggerAt = triggerAt,
    startFull = startFull,
    state = runCatching { AlarmFireState.valueOf(state) }.getOrDefault(AlarmFireState.FAILED),
    attempts = attempts,
    claimed = claimed,
    lastError = lastError,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

class WellbeingRepositoryImpl(private val dao: WellbeingDao) : WellbeingRepository {
    override fun observeAll(): Flow<List<Wellbeing>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun get(date: LocalDate): Wellbeing? = dao.get(date.toString())?.toDomain()
    override suspend fun save(wellbeing: Wellbeing) = dao.save(wellbeing.toEntity())
}
