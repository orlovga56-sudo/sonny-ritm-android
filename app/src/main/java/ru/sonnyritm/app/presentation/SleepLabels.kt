package ru.sonnyritm.app.presentation

import ru.sonnyritm.app.core.design.formatMinutes
import ru.sonnyritm.app.domain.model.SleepDataQuality
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource

fun SleepDataQuality.label(): String = when (this) {
    SleepDataQuality.NONE -> "нет данных"
    SleepDataQuality.SCREEN_ESTIMATE -> "оценка по экрану"
    SleepDataQuality.MANUAL_ESTIMATE -> "ручные данные"
    SleepDataQuality.IN_BED_ONLY -> "только время в постели"
    SleepDataQuality.HEALTH_STAGES -> "стадии Health Connect"
}

fun SleepDataQuality.explanation(): String = when (this) {
    SleepDataQuality.NONE -> "Продолжительность сна неизвестна."
    SleepDataQuality.SCREEN_ESTIMATE ->
        "Приблизительная оценка по событиям экрана. Выключенный экран не всегда означает сон."
    SleepDataQuality.MANUAL_ESTIMATE -> "Время и продолжительность внесены или исправлены вручную."
    SleepDataQuality.IN_BED_ONLY ->
        "Источник передал только начало и конец сессии. Время в постели не равно продолжительности сна."
    SleepDataQuality.HEALTH_STAGES -> "Продолжительность сна рассчитана по стадиям, которые передал источник."
}

fun SleepSource.label(): String = when (this) {
    SleepSource.AUTO -> "автоматически"
    SleepSource.MANUAL -> "вручную"
    SleepSource.HEALTH_CONNECT -> "Health Connect"
}

/** "7 ч 30 мин" when sleep is known, otherwise an explicit "неизвестно". */
fun SleepNight.sleepDurationText(): String =
    estimatedSleepMinutes?.let { formatMinutes(it) } ?: "продолжительность неизвестна"

fun SleepNight.inBedText(): String = formatMinutes(inBedMinutes)

fun SleepNight.hasStageBreakdown(): Boolean =
    deepSleepMinutes != null || remSleepMinutes != null || lightSleepMinutes != null
