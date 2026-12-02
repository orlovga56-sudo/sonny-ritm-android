package ru.sonnyritm.app.domain.usecase

import ru.sonnyritm.app.domain.model.Recommendation
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepStats
import ru.sonnyritm.app.domain.model.Wellbeing
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sqrt

object SleepAnalytics {
    fun stats(
        nights: List<SleepNight>,
        wellbeing: List<Wellbeing>,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): SleepStats {
        val filtered = nights.filter { it.date in from..to }
        if (filtered.isEmpty()) return SleepStats()
        val withSleep = filtered.filter { (it.estimatedSleepMinutes ?: 0) > 0 }
        val beds = filtered.map {
            val t = it.bedTime.atZone(zone).toLocalTime()
            val m = t.hour * 60 + t.minute
            if (m < 12 * 60) m + 24 * 60 else m
        }
        val wakes = filtered.map {
            val t = it.wakeTime.atZone(zone).toLocalTime()
            t.hour * 60 + t.minute
        }
        val meanBed = beds.average()
        val regularity = if (beds.size > 1) {
            sqrt(beds.sumOf { (it - meanBed) * (it - meanBed) } / beds.size).roundToInt()
        } else null
        val scores = wellbeing.filter { it.date in from..to }.map { it.score }
        return SleepStats(
            nights = filtered.size,
            avgSleepMinutes = withSleep.map { it.estimatedSleepMinutes!! }.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgBedMinutes = beds.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgWakeMinutes = wakes.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            avgInactivityMinutes = filtered.map { it.inactivityMinutes }.average().roundToInt(),
            avgAwakenings = filtered.map { it.awakenings }.average(),
            avgWellbeing = scores.takeIf { it.isNotEmpty() }?.average(),
            regularityMinutes = regularity,
            nightsWithData = withSleep.size,
        )
    }

    fun recommendations(stats: SleepStats, teenMode: Boolean): List<Recommendation> {
        val list = mutableListOf<Recommendation>()
        if (stats.nights == 0) {
            list += Recommendation(
                "Начните с наблюдения",
                "Дайте приложению несколько ночей или отметьте сон вручную — тогда рекомендации станут персональными.",
                Recommendation.Kind.RHYTHM,
            )
            return list
        }
        val regularity = stats.regularityMinutes
        if (regularity == null || regularity > 45) {
            list += Recommendation(
                "Старайтесь ложиться и вставать примерно в одно время",
                "Разница во времени отхода ко сну больше 45 минут сбивает внутренние часы. Выберите реалистичное окно и держите его даже в выходные.",
                Recommendation.Kind.RHYTHM,
            )
        } else {
            list += Recommendation(
                "Ритм уже довольно стабильный",
                "Ваше время отхода ко сну меняется незначительно. Продолжайте поддерживать этот режим — особенно в выходные.",
                Recommendation.Kind.RHYTHM,
            )
        }
        val sleep = stats.avgSleepMinutes
        if (sleep != null && sleep < 7 * 60) {
            list += Recommendation(
                "Дайте себе больше времени на сон",
                "В среднем получается около ${sleep / 60} ч ${sleep % 60} мин. Попробуйте сдвинуть отход ко сну на 20–30 минут раньше, а не сокращать сон ради дел.",
                Recommendation.Kind.EVENING,
            )
        }
        if (teenMode) {
            list += Recommendation(
                "Подросткам обычно нужно 8–10 часов сна",
                "Это ориентир, а не медицинская рекомендация. Если постоянно хочется спать днём, стоит обсудить режим со взрослым или врачом.",
                Recommendation.Kind.RHYTHM,
            )
        }
        list += Recommendation(
            "Ограничивайте яркий экран перед сном",
            "За 30–60 минут до сна уменьшите яркость и уберите ленту новостей. Спокойное занятие помогает переключиться.",
            Recommendation.Kind.SCREEN,
        )
        list += Recommendation(
            "Подготавливайтесь ко сну заранее",
            "Приглушите свет, проветрите комнату и сделайте несколько спокойных вдохов. Температура около 18–20 °C обычно комфортнее для сна.",
            Recommendation.Kind.COMFORT,
        )
        list += Recommendation(
            "Избегайте кофеина во второй половине дня",
            "Кофе, крепкий чай и энергетики могут действовать несколько часов. Если сон не наступает, попробуйте убрать их после обеда.",
            Recommendation.Kind.EVENING,
        )
        list += Recommendation(
            "Получайте дневной свет после пробуждения",
            "15–20 минут на улице или у окна утром помогают организму понять, что день начался.",
            Recommendation.Kind.MORNING,
        )
        return list
    }

    fun weeklyRegularity(nights: List<SleepNight>): List<Int> =
        nights.take(7).reversed().map { it.estimatedSleepMinutes ?: 0 }
}
