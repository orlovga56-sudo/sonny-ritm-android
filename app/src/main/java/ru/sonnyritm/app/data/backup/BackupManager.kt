package ru.sonnyritm.app.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.sonnyritm.app.data.local.BackupRestoreJournalEntity
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.repository.toDomain
import ru.sonnyritm.app.data.repository.toEntity
import ru.sonnyritm.app.domain.backup.BackupAlarm
import ru.sonnyritm.app.domain.backup.BackupCodec
import ru.sonnyritm.app.domain.backup.BackupDecodeResult
import ru.sonnyritm.app.domain.backup.BackupFile
import ru.sonnyritm.app.domain.backup.BackupInterval
import ru.sonnyritm.app.domain.backup.BackupNight
import ru.sonnyritm.app.domain.backup.BackupSettings
import ru.sonnyritm.app.domain.backup.BackupSummary
import ru.sonnyritm.app.domain.backup.BackupWellbeing
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepInterval
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.model.WeeklySleepPlan
import ru.sonnyritm.app.domain.model.Wellbeing
import ru.sonnyritm.app.domain.repository.SettingsRepository
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate

/**
 * Explicit outcome of startup recovery. "No journal" is not an error and must
 * never be represented by the same boolean as a failed recovery.
 */
sealed interface BackupRecoveryResult {
    data object NoRecoveryNeeded : BackupRecoveryResult

    data class Recovered(
        val committed: Boolean,
        val message: String,
    ) : BackupRecoveryResult

    data class Failed(
        val committed: Boolean,
        val message: String,
    ) : BackupRecoveryResult
}

class BackupManager(
    private val context: Context,
    private val database: SleepDatabase,
    private val settingsRepository: SettingsRepository,
    private val appVersion: String,
) {
    private companion object {
        const val PHASE_STARTED = "STARTED"
        const val PHASE_DATABASE_COMMITTED = "DATABASE_COMMITTED"

        val settingsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
    suspend fun exportJson(): String {
        val settings = settingsRepository.settings.first()
        val nights = database.sleepDao().getAllNights().map { it.toDomain() }
        val alarms = database.alarmDao().getAll().map { it.toDomain() }
        val wellbeing = database.wellbeingDao().getAll().map { it.toDomain() }
        return BackupCodec.encode(
            BackupFile(
                exportedAt = Instant.now().toEpochMilli(),
                appVersion = appVersion,
                nights = nights.map { it.toBackup() },
                alarms = alarms.map { it.toBackup() },
                wellbeing = wellbeing.map { it.toBackup() },
                settings = settings.toBackup(),
            )
        )
    }

    suspend fun writeTo(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val text = exportJson()
            val stream = context.contentResolver.openOutputStream(uri)
                ?: error("Не удалось открыть файл для записи.")
            stream.use { it.write(text.toByteArray(StandardCharsets.UTF_8)) }
        }
    }

    suspend fun importFrom(uri: Uri): Result<BackupSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val text = readLimited(uri)
            importJson(text).getOrThrow()
        }
    }

    /**
     * All operations that can change the restore journal or user settings are
     * serialized by one mutex. A new import can never start while recovery or
     * another import is still running.
     */
    suspend fun importJson(text: String): Result<BackupSummary> = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            runCatching {
                val decoded = when (val result = BackupCodec.decode(text)) {
                    is BackupDecodeResult.Success -> result.file
                    is BackupDecodeResult.Error -> error(result.message)
                }
                restoreLocked(decoded)
            }
        }
    }

    /**
     * Restores a decoded backup.
     *
     * Room and DataStore cannot share a transaction, therefore the operation is
     * guarded by a durable journal:
     * 1. write the previous and target settings plus phase STARTED;
     * 2. apply settings in DataStore;
     * 3. import Room data and write phase DATABASE_COMMITTED in the *same*
     *    Room transaction;
     * 4. delete the journal.
     *
     * A crash before step 4 is repaired by [recoverInterruptedRestore] on the
     * next launch: STARTED rolls the settings back, DATABASE_COMMITTED finishes
     * the restore. The journal itself is removed by the Room transaction when it
     * rolls back, so no half-imported rows survive a failure.
     */
    private val operationMutex = Mutex()

    private suspend fun restoreLocked(file: BackupFile): BackupSummary {
        var nightsImported = 0
        var nightsSkipped = 0
        var alarmsImported = 0
        var alarmsSkipped = 0
        var wellbeingImported = 0
        var wellbeingSkipped = 0

        val previousSettings = settingsRepository.settings.first()
        val targetSettings = previousSettings.copy(
            onboardingComplete = file.settings.onboardingComplete || previousSettings.onboardingComplete,
            displayName = file.settings.displayName,
            sleepLatencyMinutes = file.settings.sleepLatencyMinutes,
            teenMode = file.settings.teenMode,
            healthConnectEnabled = file.settings.healthConnectEnabled,
            useAutomaticTracking = file.settings.useAutomaticTracking,
            morningPlan = file.settings.morningPlan,
            alarmDefaultSoundKey = file.settings.alarmDefaultSoundKey,
            alarmDefaultVolume = file.settings.alarmDefaultVolume.coerceIn(0f, 1f),
            alarmDefaultLouder = file.settings.alarmDefaultLouder,
            alarmDefaultFallbackSoundKey = file.settings.alarmDefaultFallbackSoundKey,
            // manualSleepStartedAt is deliberately preserved: an old backup must
            // not resume an in-progress manual sleep and produce an implausibly
            // long record.
            manualSleepStartedAt = previousSettings.manualSleepStartedAt,
        )
        val journal = database.backupRestoreJournalDao()
        // Never overwrite any unfinished journal, including DATABASE_COMMITTED.
        // Recovery must finish or roll back the previous operation first; if it
        // cannot, the import is rejected instead of silently replacing state.
        if (journal.get() != null) {
            when (val recovery = recoverLocked()) {
                is BackupRecoveryResult.Failed -> {
                    error("Предыдущее восстановление не завершено: ${recovery.message}")
                }
                BackupRecoveryResult.NoRecoveryNeeded -> {
                    // The journal disappeared between the two reads. Re-check
                    // below to preserve the single-row invariant.
                }
                is BackupRecoveryResult.Recovered -> Unit
            }
            check(journal.get() == null) {
                "Журнал восстановления не удалось очистить; новый импорт запрещён."
            }
        }
        journal.put(
            BackupRestoreJournalEntity(
                phase = PHASE_STARTED,
                previousSettings = settingsJson.encodeToString(previousSettings.toBackup()),
                targetSettings = settingsJson.encodeToString(targetSettings.toBackup()),
                startedAt = Instant.now().toEpochMilli(),
            )
        )

        try {
            settingsRepository.update { current ->
                targetSettings.copy(manualSleepStartedAt = current.manualSleepStartedAt)
            }

            database.withTransaction {
                for (night in file.nights) {
                    if (database.sleepDao().getNight(night.date) != null) {
                        nightsSkipped++
                        continue
                    }
                    val domain = night.toDomain()
                    database.sleepDao().saveNight(
                        domain.toEntity(),
                        domain.intervals.map { it.toEntity(0) },
                    )
                    nightsImported++
                }

                val existingAlarms = database.alarmDao().getAll().toMutableList()
                for (alarm in file.alarms) {
                    val duplicate = existingAlarms.any {
                        it.hour == alarm.hour &&
                            it.minute == alarm.minute &&
                            it.label == alarm.label &&
                            it.daysMask == alarm.daysMask &&
                            it.soundKey == alarm.soundKey &&
                            it.repeatWeekly == alarm.repeatWeekly
                    }
                    if (duplicate) {
                        alarmsSkipped++
                    } else {
                        val entity = alarm.toDomain().copy(id = 0).toEntity()
                        database.alarmDao().insert(entity)
                        existingAlarms += entity
                        alarmsImported++
                    }
                }

                for (item in file.wellbeing) {
                    if (database.wellbeingDao().get(item.date) != null) {
                        wellbeingSkipped++
                    } else {
                        database.wellbeingDao().save(item.toDomain().toEntity())
                        wellbeingImported++
                    }
                }

                // Committed atomically with the imported rows. Startup can now
                // safely finish the DataStore part even if the process dies
                // before the journal row is deleted below.
                journal.put(
                    BackupRestoreJournalEntity(
                        phase = PHASE_DATABASE_COMMITTED,
                        previousSettings = settingsJson.encodeToString(previousSettings.toBackup()),
                        targetSettings = settingsJson.encodeToString(targetSettings.toBackup()),
                        startedAt = Instant.now().toEpochMilli(),
                    )
                )
            }
        } catch (error: Throwable) {
            // withTransaction has rolled the database back. Restore the settings
            // as well; only drop the journal when the rollback really succeeded,
            // otherwise startup recovery will retry it.
            val rolledBack = runCatching {
                settingsRepository.update { current ->
                    previousSettings.copy(manualSleepStartedAt = current.manualSleepStartedAt)
                }
            }.isSuccess
            if (rolledBack) runCatching { journal.clear() }
            throw error
        }

        // A failure here leaves a DATABASE_COMMITTED journal, which recovery
        // handles idempotently by applying the same target settings again.
        runCatching { journal.clear() }

        return BackupSummary(
            nightsImported = nightsImported,
            nightsSkipped = nightsSkipped,
            alarmsImported = alarmsImported,
            alarmsSkipped = alarmsSkipped,
            wellbeingImported = wellbeingImported,
            wellbeingSkipped = wellbeingSkipped,
            settingsRestored = true,
        )
    }

    /**
     * Called on application start. See [restoreLocked] for the journal protocol.
     * Never touches nights, alarms or wellbeing: those are already atomic in
     * Room, so only the DataStore part needs repair.
     */
    suspend fun recoverInterruptedRestore(): BackupRecoveryResult = withContext(Dispatchers.IO) {
        operationMutex.withLock { recoverLocked() }
    }

    private suspend fun recoverLocked(): BackupRecoveryResult {
        val journal = database.backupRestoreJournalDao()
        val entry = runCatching { journal.get() }.getOrElse { error ->
            return BackupRecoveryResult.Failed(
                committed = false,
                message = "Не удалось прочитать журнал восстановления: ${error.message ?: "неизвестная ошибка"}",
            )
        } ?: return BackupRecoveryResult.NoRecoveryNeeded

        val committed = entry.phase == PHASE_DATABASE_COMMITTED
        if (!committed && entry.phase != PHASE_STARTED) {
            return BackupRecoveryResult.Failed(
                committed = false,
                message = "Неизвестная фаза журнала восстановления: ${entry.phase}",
            )
        }
        val encoded = if (committed) entry.targetSettings else entry.previousSettings
        return try {
            val restored = settingsJson.decodeFromString<BackupSettings>(encoded).toDomain()
            settingsRepository.update { current ->
                restored.copy(manualSleepStartedAt = current.manualSleepStartedAt)
            }
            journal.clear()
            BackupRecoveryResult.Recovered(
                committed = committed,
                message = if (committed) {
                    "Прерванное восстановление завершено."
                } else {
                    "Прерванное восстановление отменено, настройки возвращены к предыдущим."
                },
            )
        } catch (error: Throwable) {
            // Keep the journal: the next launch will try again rather than
            // silently leaving a half-restored configuration.
            BackupRecoveryResult.Failed(
                committed = committed,
                message = error.message ?: "неизвестная ошибка восстановления",
            )
        }
    }

    private fun readLimited(uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("Не удалось открыть файл.")
        val buffer = ByteArray(16 * 1024)
        val output = java.io.ByteArrayOutputStream()
        stream.use {
            while (true) {
                val read = it.read(buffer)
                if (read <= 0) break
                output.write(buffer, 0, read)
                if (output.size() > BackupCodec.MAX_BYTES) {
                    error("Файл слишком большой для резервной копии.")
                }
            }
        }
        return output.toString(StandardCharsets.UTF_8.name())
    }
}

private fun SleepNight.toBackup() = BackupNight(
    date = date.toString(),
    bedTime = bedTime.toEpochMilli(),
    wakeTime = wakeTime.toEpochMilli(),
    lastActivity = lastActivity?.toEpochMilli(),
    inactivityMinutes = inactivityMinutes,
    estimatedSleepMinutes = estimatedSleepMinutes,
    awakenings = awakenings,
    confidence = confidence.name,
    source = source.name,
    note = note,
    deepSleepMinutes = deepSleepMinutes,
    remSleepMinutes = remSleepMinutes,
    lightSleepMinutes = lightSleepMinutes,
    manuallyEdited = manuallyEdited,
    intervals = intervals.map { BackupInterval(it.start.toEpochMilli(), it.end.toEpochMilli()) },
)

private fun BackupNight.toDomain() = SleepNight(
    date = LocalDate.parse(date),
    bedTime = Instant.ofEpochMilli(bedTime),
    wakeTime = Instant.ofEpochMilli(wakeTime),
    lastActivity = lastActivity?.let(Instant::ofEpochMilli),
    inactivityMinutes = inactivityMinutes,
    estimatedSleepMinutes = estimatedSleepMinutes,
    awakenings = awakenings,
    confidence = runCatching { SleepConfidence.valueOf(confidence) }.getOrDefault(SleepConfidence.NONE),
    source = runCatching { SleepSource.valueOf(source) }.getOrDefault(SleepSource.MANUAL),
    intervals = intervals.map { SleepInterval(Instant.ofEpochMilli(it.start), Instant.ofEpochMilli(it.end)) },
    note = note,
    deepSleepMinutes = deepSleepMinutes,
    remSleepMinutes = remSleepMinutes,
    lightSleepMinutes = lightSleepMinutes,
    manuallyEdited = manuallyEdited,
)

private fun Alarm.toBackup() = BackupAlarm(
    hour = hour,
    minute = minute,
    label = label,
    daysMask = ru.sonnyritm.app.domain.model.AlarmMath.dayMask(days),
    soundKey = soundKey,
    volume = volume,
    louder = louder,
    fallbackSoundKey = fallbackSoundKey,
    gradual = gradual,
    windowMinutes = windowMinutes,
    enabled = enabled,
    repeatWeekly = repeatWeekly,
    snoozeMinutes = snoozeMinutes,
    lastTriggered = lastTriggered?.toEpochMilli(),
)

private fun BackupAlarm.toDomain() = Alarm(
    hour = hour,
    minute = minute,
    label = label,
    days = ru.sonnyritm.app.domain.model.AlarmMath.daysFromMask(daysMask),
    soundKey = soundKey,
    volume = volume,
    louder = louder,
    fallbackSoundKey = fallbackSoundKey,
    gradual = gradual,
    windowMinutes = windowMinutes,
    enabled = enabled,
    repeatWeekly = repeatWeekly,
    snoozeMinutes = snoozeMinutes,
    lastTriggered = lastTriggered?.let(Instant::ofEpochMilli),
)

private fun Wellbeing.toBackup() = BackupWellbeing(date.toString(), score, note)

private fun BackupWellbeing.toDomain() = Wellbeing(LocalDate.parse(date), score, note)

private fun UserSettings.toBackup() = BackupSettings(
    onboardingComplete = onboardingComplete,
    displayName = displayName,
    sleepLatencyMinutes = sleepLatencyMinutes,
    teenMode = teenMode,
    healthConnectEnabled = healthConnectEnabled,
    useAutomaticTracking = useAutomaticTracking,
    morningPlan = morningPlan,
    alarmDefaultSoundKey = alarmDefaultSoundKey,
    alarmDefaultVolume = alarmDefaultVolume,
    alarmDefaultLouder = alarmDefaultLouder,
    alarmDefaultFallbackSoundKey = alarmDefaultFallbackSoundKey,
    sleepPlanDesiredMinutes = sleepPlanDesiredMinutes,
    sleepPlanBedtimeMinutes = sleepPlanBedtimeMinutes,
    eveningReminderEnabled = eveningReminderEnabled,
    eveningReminderMinutesBeforeSleep = eveningReminderMinutesBeforeSleep,
    weeklySleepPlan = weeklySleepPlan.encode(),
)

private fun BackupSettings.toDomain() = UserSettings(
    onboardingComplete = onboardingComplete,
    displayName = displayName,
    sleepLatencyMinutes = sleepLatencyMinutes,
    teenMode = teenMode,
    healthConnectEnabled = healthConnectEnabled,
    useAutomaticTracking = useAutomaticTracking,
    morningPlan = morningPlan,
    alarmDefaultSoundKey = alarmDefaultSoundKey,
    alarmDefaultVolume = alarmDefaultVolume,
    alarmDefaultLouder = alarmDefaultLouder,
    alarmDefaultFallbackSoundKey = alarmDefaultFallbackSoundKey,
    sleepPlanDesiredMinutes = sleepPlanDesiredMinutes.coerceIn(240, 600),
    sleepPlanBedtimeMinutes = sleepPlanBedtimeMinutes?.takeIf { it in 0..1439 },
    eveningReminderEnabled = eveningReminderEnabled,
    eveningReminderMinutesBeforeSleep = eveningReminderMinutesBeforeSleep.coerceIn(0, 120),
    weeklySleepPlan = WeeklySleepPlan.decode(weeklySleepPlan),
)
