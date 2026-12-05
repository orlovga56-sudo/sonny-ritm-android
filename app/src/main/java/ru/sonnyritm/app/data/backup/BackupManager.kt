package ru.sonnyritm.app.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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
import ru.sonnyritm.app.domain.model.Wellbeing
import ru.sonnyritm.app.domain.repository.SettingsRepository
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate

class BackupManager(
    private val context: Context,
    private val database: SleepDatabase,
    private val settingsRepository: SettingsRepository,
    private val appVersion: String,
) {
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

    suspend fun importJson(text: String): Result<BackupSummary> = runCatching {
        val decoded = when (val result = BackupCodec.decode(text)) {
            is BackupDecodeResult.Success -> result.file
            is BackupDecodeResult.Error -> error(result.message)
        }
        restore(decoded)
    }

    private suspend fun restore(file: BackupFile): BackupSummary {
        var nightsImported = 0
        var nightsSkipped = 0
        var alarmsImported = 0
        var alarmsSkipped = 0
        var wellbeingImported = 0
        var wellbeingSkipped = 0

        // Settings live in DataStore, so they cannot join the Room transaction.
        // Apply them first and roll them back if the database part fails: the
        // user either gets the whole backup or no changes at all.
        val previousSettings = settingsRepository.settings.first()
        try {
            settingsRepository.update { current ->
                current.copy(
                    onboardingComplete = file.settings.onboardingComplete || current.onboardingComplete,
                    displayName = file.settings.displayName,
                    sleepLatencyMinutes = file.settings.sleepLatencyMinutes,
                    teenMode = file.settings.teenMode,
                    healthConnectEnabled = file.settings.healthConnectEnabled,
                    useAutomaticTracking = file.settings.useAutomaticTracking,
                    morningPlan = file.settings.morningPlan,
                    // manualSleepStartedAt is deliberately preserved: an old
                    // backup must not resume an in-progress manual sleep and
                    // produce an implausibly long record.
                )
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
            }
        } catch (error: Throwable) {
            runCatching { settingsRepository.update { previousSettings } }
            throw error
        }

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
    gradual = gradual,
    windowMinutes = windowMinutes,
    enabled = enabled,
    repeatWeekly = repeatWeekly,
    snoozeMinutes = snoozeMinutes,
    lastTriggered = lastTriggered?.let(Instant::ofEpochMilli),
)

private fun Wellbeing.toBackup() = BackupWellbeing(date.toString(), score, note)

private fun BackupWellbeing.toDomain() = Wellbeing(LocalDate.parse(date), score, note)

private fun ru.sonnyritm.app.domain.model.UserSettings.toBackup() = BackupSettings(
    onboardingComplete = onboardingComplete,
    displayName = displayName,
    sleepLatencyMinutes = sleepLatencyMinutes,
    teenMode = teenMode,
    healthConnectEnabled = healthConnectEnabled,
    useAutomaticTracking = useAutomaticTracking,
    morningPlan = morningPlan,
)
