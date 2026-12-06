package ru.sonnyritm.app.data.repository

import ru.sonnyritm.app.data.local.AlarmEntity
import ru.sonnyritm.app.data.local.SleepIntervalEntity
import ru.sonnyritm.app.data.local.SleepNightEntity
import ru.sonnyritm.app.data.local.SleepNightWithIntervals
import ru.sonnyritm.app.data.local.WellbeingEntity
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepInterval
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource
import ru.sonnyritm.app.domain.model.Wellbeing
import java.time.Instant
import java.time.LocalDate

fun SleepNightWithIntervals.toDomain(): SleepNight = SleepNight(
    id = night.id,
    date = LocalDate.parse(night.nightDate),
    bedTime = Instant.ofEpochMilli(night.bedTime),
    wakeTime = Instant.ofEpochMilli(night.wakeTime),
    lastActivity = night.lastActivity?.let(Instant::ofEpochMilli),
    inactivityMinutes = night.inactivityMinutes,
    estimatedSleepMinutes = night.estimatedSleepMinutes,
    awakenings = night.awakenings,
    confidence = runCatching { SleepConfidence.valueOf(night.confidence) }.getOrDefault(SleepConfidence.NONE),
    source = runCatching { SleepSource.valueOf(night.source) }.getOrDefault(SleepSource.MANUAL),
    intervals = intervals.sortedBy { it.start }.map { SleepInterval(Instant.ofEpochMilli(it.start), Instant.ofEpochMilli(it.end)) },
    note = night.note,
    deepSleepMinutes = night.deepSleepMinutes,
    remSleepMinutes = night.remSleepMinutes,
    lightSleepMinutes = night.lightSleepMinutes,
    manuallyEdited = night.manuallyEdited,
)

fun SleepNight.toEntity(): SleepNightEntity = SleepNightEntity(
    id = id,
    nightDate = date.toString(),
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
)

fun SleepInterval.toEntity(nightId: Long): SleepIntervalEntity = SleepIntervalEntity(
    nightId = nightId,
    start = start.toEpochMilli(),
    end = end.toEpochMilli(),
)

fun AlarmEntity.toDomain(): Alarm = Alarm(
    id = id,
    hour = hour,
    minute = minute,
    label = label,
    days = AlarmMath.daysFromMask(daysMask),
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
    scheduleRevision = scheduleRevision.toLong(),
)

fun Alarm.toEntity(): AlarmEntity = AlarmEntity(
    id = id,
    hour = hour,
    minute = minute,
    label = label,
    daysMask = AlarmMath.dayMask(days),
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
    scheduleRevision = scheduleRevision.toInt(),
)

fun WellbeingEntity.toDomain(): Wellbeing = Wellbeing(LocalDate.parse(date), score, note)

fun Wellbeing.toEntity(): WellbeingEntity = WellbeingEntity(date.toString(), score, note)
