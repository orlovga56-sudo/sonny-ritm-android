package ru.sonnyritm.app.domain.backup

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepSource
import java.time.LocalDate

sealed interface BackupDecodeResult {
    data class Success(val file: BackupFile) : BackupDecodeResult
    data class Error(val message: String) : BackupDecodeResult
}

/**
 * Pure JSON codec + validation. All checks are done before anything touches
 * the database, so a truncated or foreign file can never partially overwrite
 * local data.
 */
object BackupCodec {
    const val FORMAT = "sleep-rhythm-backup"
    const val CURRENT_VERSION = 3
    const val MAX_BYTES = 8 * 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        isLenient = false
    }

    fun encode(file: BackupFile): String = json.encodeToString(file)

    fun decode(text: String): BackupDecodeResult {
        if (text.isBlank()) return BackupDecodeResult.Error("Файл пуст.")
        if (text.length > MAX_BYTES) return BackupDecodeResult.Error("Файл слишком большой для резервной копии.")
        val file = try {
            json.decodeFromString<BackupFile>(text)
        } catch (_: Exception) {
            return BackupDecodeResult.Error("Файл повреждён или это не резервная копия «Сонного Ритма».")
        }
        validate(file)?.let { return BackupDecodeResult.Error(it) }
        return BackupDecodeResult.Success(file)
    }

    fun validate(file: BackupFile): String? {
        if (file.format != FORMAT) return "Неизвестный формат файла: ${file.format}."
        if (file.version !in 1..CURRENT_VERSION) {
            return if (file.version > CURRENT_VERSION) {
                "Файл создан более новой версией приложения (${file.version}). Обновите приложение."
            } else {
                "Неподдерживаемая версия резервной копии: ${file.version}."
            }
        }
        if (file.exportedAt <= 0) return "В файле нет корректной даты экспорта."
        if (file.nights.size > 10_000 || file.alarms.size > 1_000 || file.wellbeing.size > 10_000) {
            return "Слишком много записей в резервной копии."
        }

        val dates = mutableSetOf<String>()
        for (night in file.nights) {
            val date = runCatching { LocalDate.parse(night.date) }.getOrNull()
                ?: return "Некорректная дата сна: ${night.date}."
            if (!dates.add(night.date)) return "В файле повторяется ночь за ${night.date}."
            if (night.wakeTime <= night.bedTime) return "Некорректный интервал сна за ${night.date}: пробуждение раньше засыпания."
            val inBed = (night.wakeTime - night.bedTime) / 60_000L
            if (inBed < 1 || inBed >= 24 * 60) return "Некорректная продолжительность сна за ${night.date}."
            if (night.estimatedSleepMinutes != null && night.estimatedSleepMinutes !in 0..(inBed.toInt())) {
                return "Продолжительность сна за ${night.date} больше времени в постели."
            }
            if (night.confidence !in SleepConfidence.entries.map { it.name }) {
                return "Неизвестная оценка достоверности за ${night.date}."
            }
            if (night.source !in SleepSource.entries.map { it.name }) {
                return "Неизвестный источник данных за ${night.date}."
            }
            if (listOfNotNull(night.deepSleepMinutes, night.remSleepMinutes, night.lightSleepMinutes)
                    .any { it < 0 || it > inBed.toInt() }
            ) {
                return "Некорректные стадии сна за ${night.date}."
            }
            if (night.intervals.size > 200) return "Слишком много интервалов за ${night.date}."
            for (interval in night.intervals) {
                if (interval.end <= interval.start) return "Некорректный интервал за ${night.date}."
            }
            if (date.year < 1970 || date.year > 2200) return "Некорректная дата сна: ${night.date}."
        }

        for (alarm in file.alarms) {
            if (alarm.hour !in 0..23 || alarm.minute !in 0..59) return "Некорректное время будильника."
            if (alarm.daysMask !in 0..127) return "Некорректные дни недели будильника."
            if (alarm.volume !in 0f..1f) return "Некорректная громкость будильника."
            if (alarm.windowMinutes !in 0..60) return "Некорректное окно мягкого пробуждения."
            if (alarm.snoozeMinutes !in 0..60) return "Некорректный интервал откладывания."
            // soundKey can be a persisted content URI for a user's own audio
            // file, so the limit only guards against absurd payloads.
            if (alarm.label.length > 100 || alarm.soundKey.length > 4_096) return "Слишком длинное поле будильника."
            if (alarm.fallbackSoundKey.length > 4_096) return "Слишком длинная резервная мелодия будильника."
        }

        for (item in file.wellbeing) {
            runCatching { LocalDate.parse(item.date) }.getOrNull()
                ?: return "Некорректная дата самочувствия: ${item.date}."
            if (item.score !in 0..5) return "Некорректная оценка самочувствия."
            if (item.note.length > 500) return "Слишком длинная заметка о самочувствии."
        }

        if (file.settings.sleepLatencyMinutes !in 0..120) return "Некорректная задержка засыпания."
        if (file.settings.displayName.length > 100) return "Слишком длинное имя."
        if (file.settings.morningPlan.length > 2_000) return "Слишком длинный план на день."
        if (file.settings.alarmDefaultVolume !in 0f..1f) return "Некорректная громкость будильника по умолчанию."
        if (file.settings.alarmDefaultSoundKey.length > 4_096) return "Слишком длинная мелодия по умолчанию."
        if (file.settings.alarmDefaultFallbackSoundKey.length > 4_096) return "Слишком длинная резервная мелодия по умолчанию."
        if (file.settings.sleepPlanDesiredMinutes !in 240..600) return "Некорректная желаемая продолжительность сна."
        file.settings.sleepPlanBedtimeMinutes?.let {
            if (it !in 0..1439) return "Некорректное ручное время отхода ко сну."
        }
        if (file.settings.eveningReminderMinutesBeforeSleep !in 0..120) return "Некорректное время вечернего напоминания."
        if (file.settings.weeklySleepPlan.length > 2_000) return "Слишком длинное расписание сна по дням недели."
        return null
    }
}
