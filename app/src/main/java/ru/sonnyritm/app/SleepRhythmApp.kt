package ru.sonnyritm.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.sonnyritm.app.core.alarm.AlarmScheduler
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.core.tracking.SleepAggregationWorker
import ru.sonnyritm.app.core.tracking.UsageStatsSleepTracker
import ru.sonnyritm.app.data.healthconnect.HealthConnectManager
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.preferences.SettingsRepositoryImpl
import ru.sonnyritm.app.data.repository.AlarmRepositoryImpl
import ru.sonnyritm.app.data.repository.SleepRepositoryImpl
import ru.sonnyritm.app.data.repository.WellbeingRepositoryImpl
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.repository.AlarmRepository
import ru.sonnyritm.app.domain.repository.HealthConnectRepository
import ru.sonnyritm.app.domain.repository.SettingsRepository
import ru.sonnyritm.app.domain.repository.SleepRepository
import ru.sonnyritm.app.domain.repository.WellbeingRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database = Room.databaseBuilder(appContext, SleepDatabase::class.java, "sleep_rhythm.db")
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()

    val sleepRepository: SleepRepository = SleepRepositoryImpl(database.sleepDao(), database.wellbeingDao())
    val alarmRepository: AlarmRepository = AlarmRepositoryImpl(database.alarmDao())
    val wellbeingRepository: WellbeingRepository = WellbeingRepositoryImpl(database.wellbeingDao())
    val settingsRepository: SettingsRepository = SettingsRepositoryImpl(appContext)
    val usageTracker = UsageStatsSleepTracker(appContext)
    val alarmScheduler = AlarmScheduler(appContext)
    val healthConnect: HealthConnectRepository = HealthConnectManager(appContext)

    suspend fun currentSettings(): UserSettings = settingsRepository.settings.first()

    suspend fun importHealthSleep(): Boolean {
        val imported = healthConnect.importLastNight() ?: return false
        val date = imported.wakeTime.atZone(ZoneId.systemDefault()).toLocalDate()
        val minutes = ((imported.wakeTime.epochSecond - imported.bedTime.epochSecond) / 60).toInt().coerceAtLeast(0)
        sleepRepository.saveNight(
            SleepNight(
                date = date,
                bedTime = imported.bedTime,
                wakeTime = imported.wakeTime,
                lastActivity = imported.bedTime,
                inactivityMinutes = minutes,
                estimatedSleepMinutes = minutes,
                awakenings = 0,
                confidence = ru.sonnyritm.app.domain.model.SleepConfidence.LOW,
                source = SleepSource.HEALTH_CONNECT,
                intervals = listOf(ru.sonnyritm.app.domain.model.SleepInterval(imported.bedTime, imported.wakeTime)),
                note = "Источник: ${imported.sourceLabel}",
            )
        )
        return true
    }

    suspend fun saveManualSleep(startedAt: Instant, wakeAt: Instant = Instant.now()): Long {
        val date = wakeAt.atZone(ZoneId.systemDefault()).toLocalDate()
        val minutes = ((wakeAt.epochSecond - startedAt.epochSecond) / 60).toInt().coerceAtLeast(0)
        return sleepRepository.saveNight(
            SleepNight(
                date = date,
                bedTime = startedAt,
                wakeTime = wakeAt,
                lastActivity = startedAt,
                inactivityMinutes = minutes,
                estimatedSleepMinutes = minutes,
                awakenings = 0,
                confidence = ru.sonnyritm.app.domain.model.SleepConfidence.LOW,
                source = SleepSource.MANUAL,
                intervals = listOf(ru.sonnyritm.app.domain.model.SleepInterval(startedAt, wakeAt)),
                note = "Ручная отметка",
            )
        )
    }

    suspend fun detectAndSave(): Boolean {
        val settings = currentSettings()
        if (!settings.useAutomaticTracking || !usageTracker.hasAccess()) return false
        val result = usageTracker.detectLastNight(Instant.now(), settings.sleepLatencyMinutes)
        if (!result.hasReliableData) return false
        val last = sleepRepository.getLastNight()
        if (last?.date == result.date) return false
        sleepRepository.saveNight(
            SleepNight(
                date = result.date,
                bedTime = result.bedTime!!,
                wakeTime = result.wakeTime!!,
                lastActivity = result.lastActivity,
                inactivityMinutes = result.inactivityMinutes,
                estimatedSleepMinutes = result.estimatedSleepMinutes,
                awakenings = result.awakenings,
                confidence = result.confidence,
                source = SleepSource.AUTO,
                intervals = result.intervals,
            )
        )
        return true
    }
}

class SleepRhythmApp : Application() {
    lateinit var container: AppContainer
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannels(this)
        SleepAggregationWorker.schedule(this)
        scope.launch {
            container.currentSettings().let { settings ->
                if (settings.useAutomaticTracking) container.detectAndSave()
            }
            container.alarmRepository.getAlarms().filter { it.enabled }.forEach {
                container.alarmScheduler.schedule(it)
            }
        }
    }
}
