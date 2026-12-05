package ru.sonnyritm.app

import android.app.Application
import android.content.Context
import android.util.Log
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
import ru.sonnyritm.app.data.backup.BackupManager
import ru.sonnyritm.app.data.backup.BackupRecoveryResult
import ru.sonnyritm.app.data.healthconnect.HealthConnectManager
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.preferences.SettingsRepositoryImpl
import ru.sonnyritm.app.data.repository.AlarmRepositoryImpl
import ru.sonnyritm.app.data.repository.SleepRepositoryImpl
import ru.sonnyritm.app.data.repository.WellbeingRepositoryImpl
import ru.sonnyritm.app.domain.model.HealthImportOutcome
import ru.sonnyritm.app.domain.model.HealthImportStatus
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepInterval
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.repository.AlarmRepository
import ru.sonnyritm.app.domain.repository.HealthConnectRepository
import ru.sonnyritm.app.domain.repository.SettingsRepository
import ru.sonnyritm.app.domain.repository.SleepRepository
import ru.sonnyritm.app.domain.repository.WellbeingRepository
import java.time.Instant
import java.time.ZoneId

/** Result of an automatic detection attempt, suitable for a user-facing message. */
data class DetectionOutcome(
    val saved: Boolean,
    val night: SleepNight? = null,
    val reason: String? = null,
    val alreadyRecorded: Boolean = false,
)

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database = Room.databaseBuilder(appContext, SleepDatabase::class.java, "sleep_rhythm.db")
        .addMigrations(*SleepDatabase.ALL)
        .build()

    val sleepRepository: SleepRepository = SleepRepositoryImpl(database.sleepDao(), database.wellbeingDao())
    val alarmRepository: AlarmRepository = AlarmRepositoryImpl(database.alarmDao())
    val wellbeingRepository: WellbeingRepository = WellbeingRepositoryImpl(database.wellbeingDao())
    val settingsRepository: SettingsRepository = SettingsRepositoryImpl(appContext)
    val usageTracker = UsageStatsSleepTracker(appContext)
    val alarmScheduler = AlarmScheduler(appContext)
    val healthConnect: HealthConnectRepository = HealthConnectManager(appContext)
    val backupManager = BackupManager(
        context = appContext,
        database = database,
        settingsRepository = settingsRepository,
        appVersion = BuildConfig.VERSION_NAME,
    )

    suspend fun currentSettings(): UserSettings = settingsRepository.settings.first()

    /**
     * Imports only finished, night-time Health Connect sessions.
     * - repeated imports of the same date update the same record (no duplicates);
     * - a manually corrected night is never silently overwritten;
     * - sleep duration is the sum of real stages when available, otherwise the
     *   record honestly contains only time in bed.
     */
    suspend fun importHealthSleep(now: Instant = Instant.now()): HealthImportOutcome {
        val outcome = healthConnect.importLastNight(now)
        val imported = outcome.import ?: return outcome
        val zone = ZoneId.systemDefault()
        val date = imported.wakeTime.atZone(zone).toLocalDate()
        val existing = sleepRepository.getNight(date)

        if (existing?.manuallyEdited == true) {
            return outcome.copy(
                status = HealthImportStatus.SKIPPED,
                reason = "Запись за ${date} уже исправлена вручную и не была перезаписана.",
            )
        }

        val note = buildString {
            append("Источник: ${imported.sourceLabel}.")
            if (imported.hasStages) {
                append(" Длительность сна рассчитана по стадиям, а не по времени в постели.")
            } else {
                append(" Источник не передал стадии сна: известно только время в постели.")
            }
        }
        val night = SleepNight(
            id = existing?.id ?: 0,
            date = date,
            bedTime = imported.bedTime,
            wakeTime = imported.wakeTime,
            lastActivity = null,
            inactivityMinutes = imported.inBedMinutes,
            estimatedSleepMinutes = imported.sleepMinutes,
            awakenings = 0,
            confidence = if (imported.hasStages) SleepConfidence.MEDIUM else SleepConfidence.LOW,
            source = SleepSource.HEALTH_CONNECT,
            intervals = emptyList(),
            note = note,
            deepSleepMinutes = imported.deepMinutes,
            remSleepMinutes = imported.remMinutes,
            lightSleepMinutes = imported.lightMinutes,
            manuallyEdited = false,
        )
        if (existing == null) {
            sleepRepository.saveNight(night)
        } else {
            sleepRepository.updateNight(night)
        }
        return outcome.copy(
            status = if (existing == null) HealthImportStatus.IMPORTED else HealthImportStatus.UPDATED,
            import = imported,
        )
    }

    suspend fun saveManualSleep(startedAt: Instant, wakeAt: Instant = Instant.now()): Long {
        val date = wakeAt.atZone(ZoneId.systemDefault()).toLocalDate()
        val minutes = ((wakeAt.epochSecond - startedAt.epochSecond) / 60).toInt().coerceAtLeast(0)
        return sleepRepository.saveNight(
            SleepNight(
                date = date,
                bedTime = startedAt,
                wakeTime = wakeAt,
                lastActivity = null,
                inactivityMinutes = minutes,
                estimatedSleepMinutes = minutes,
                awakenings = 0,
                confidence = SleepConfidence.LOW,
                source = SleepSource.MANUAL,
                intervals = listOf(SleepInterval(startedAt, wakeAt)),
                note = "Ручная отметка",
            )
        )
    }

    suspend fun detectAndSave(): DetectionOutcome {
        val settings = currentSettings()
        if (!settings.useAutomaticTracking) {
            return DetectionOutcome(false, reason = "Автоматическое отслеживание отключено в профиле.")
        }
        if (!usageTracker.hasAccess()) {
            return DetectionOutcome(false, reason = "Нет доступа к статистике использования. Доступно ручное внесение сна.")
        }
        val result = usageTracker.detectLastNight(Instant.now(), settings.sleepLatencyMinutes)
        if (!result.hasReliableData) {
            return DetectionOutcome(
                saved = false,
                reason = result.reason ?: "Недостаточно достоверных данных за прошедшую ночь.",
            )
        }
        val existing = sleepRepository.getNight(result.date)
        if (existing != null) {
            return DetectionOutcome(
                saved = false,
                reason = "Запись за ${result.date} уже сохранена.",
                alreadyRecorded = true,
            )
        }
        val night = SleepNight(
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
        sleepRepository.saveNight(night)
        return DetectionOutcome(saved = true, night = night)
    }

    suspend fun rescheduleAlarms() {
        alarmScheduler.rescheduleAll(alarmRepository.getAlarms())
    }

    /** Repairs a backup restore that was interrupted by a crash. */
    suspend fun recoverInterruptedRestore(): BackupRecoveryResult =
        backupManager.recoverInterruptedRestore()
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
            // Repair an interrupted backup restore before reading settings or
            // saving a detected night, otherwise half-restored settings could be
            // combined with newly written sleep data. The result decides whether
            // the auto-detection may run at all: a failed repair must not silently
            // continue with an unknown state.
            val recovery = container.recoverInterruptedRestore()
            if (!recovery.recovered) {
                Log.e(
                    "SleepRhythmApp",
                    "Interrupted restore recovery did not complete: phaseCommitted=${recovery.committed} message=${recovery.message}",
                )
            }
            container.currentSettings().let { settings ->
                if (settings.useAutomaticTracking && recovery.recovered) container.detectAndSave()
            }
            container.rescheduleAlarms()
        }
    }
}
