package ru.sonnyritm.app.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ru.sonnyritm.app.data.local.AlarmDao
import ru.sonnyritm.app.data.local.SleepDao
import ru.sonnyritm.app.data.local.WellbeingDao
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepStats
import ru.sonnyritm.app.domain.model.Wellbeing
import ru.sonnyritm.app.domain.repository.AlarmRepository
import ru.sonnyritm.app.domain.repository.SleepRepository
import ru.sonnyritm.app.domain.repository.WellbeingRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sqrt

class SleepRepositoryImpl(
    private val sleepDao: SleepDao,
    private val wellbeingDao: WellbeingDao,
) : SleepRepository {
    override fun observeNights(): Flow<List<SleepNight>> =
        sleepDao.observeNights().map { list -> list.map { it.toDomain() } }

    override fun observeLastNight(): Flow<SleepNight?> =
        sleepDao.observeLastNight().map { it?.toDomain() }

    override suspend fun getLastNight(): SleepNight? = sleepDao.getLastNight()?.toDomain()

    override suspend fun saveNight(night: SleepNight): Long =
        sleepDao.saveNight(night.toEntity(), night.intervals.map { it.toEntity(0) })

    override suspend fun deleteNight(id: Long) = sleepDao.deleteNight(id)

    override suspend fun updateNightTimes(id: Long, bedTime: Instant, wakeTime: Instant) =
        sleepDao.updateTimes(id, bedTime.toEpochMilli(), wakeTime.toEpochMilli())

    override suspend fun calculateStats(from: LocalDate, to: LocalDate): SleepStats {
        val nights = sleepDao.getNights(from.toString(), to.toString()).map { it.toDomain() }
        val wellbeing = wellbeingDao.getBetween(from.toString(), to.toString()).map { it.toDomain() }
        val zone = ZoneId.systemDefault()
        if (nights.isEmpty()) {
            return SleepStats()
        }
        val withSleep = nights.filter { it.estimatedSleepMinutes != null && it.estimatedSleepMinutes > 0 }
        val bedMinutes = nights.map {
            val m = it.bedTime.atZone(zone).toLocalTime().let { t -> t.hour * 60 + t.minute }
            if (m < 12 * 60) m + 24 * 60 else m
        }
        val wakeMinutes = nights.map {
            it.wakeTime.atZone(zone).toLocalTime().let { t -> t.hour * 60 + t.minute }
        }
        val meanBed = bedMinutes.average()
        val regularity = if (bedMinutes.size > 1) {
            sqrt(bedMinutes.sumOf { (it - meanBed) * (it - meanBed) } / bedMinutes.size).roundToInt()
        } else null
        val avgWellbeing = wellbeing.map { it.score }.takeIf { it.isNotEmpty() }?.average()
        return SleepStats(
            nights = nights.size,
            avgSleepMinutes = withSleep.takeIf { it.isNotEmpty() }?.map { it.estimatedSleepMinutes!! }?.average()?.roundToInt(),
            avgBedMinutes = bedMinutes.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgWakeMinutes = wakeMinutes.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgInactivityMinutes = nights.map { it.inactivityMinutes }.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgAwakenings = nights.map { it.awakenings }.takeIf { it.isNotEmpty() }?.average(),
            avgWellbeing = avgWellbeing,
            regularityMinutes = regularity,
            nightsWithData = withSleep.size,
        )
    }
}

class AlarmRepositoryImpl(private val dao: AlarmDao) : AlarmRepository {
    override fun observeAlarms(): Flow<List<Alarm>> = dao.observeAlarms().map { list -> list.map { it.toDomain() } }
    override suspend fun getAlarms(): List<Alarm> = dao.getAll().map { it.toDomain() }
    override suspend fun getAlarm(id: Long): Alarm? = dao.getById(id)?.toDomain()
    override suspend fun saveAlarm(alarm: Alarm): Long = dao.insert(alarm.toEntity())
    override suspend fun deleteAlarm(id: Long) = dao.delete(id)
    override suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)
    override suspend fun markTriggered(id: Long, at: Instant) = dao.markTriggered(id, at.toEpochMilli())
}

class WellbeingRepositoryImpl(private val dao: WellbeingDao) : WellbeingRepository {
    override fun observeAll(): Flow<List<Wellbeing>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun get(date: LocalDate): Wellbeing? = dao.get(date.toString())?.toDomain()
    override suspend fun save(wellbeing: Wellbeing) = dao.save(wellbeing.toEntity())
}
