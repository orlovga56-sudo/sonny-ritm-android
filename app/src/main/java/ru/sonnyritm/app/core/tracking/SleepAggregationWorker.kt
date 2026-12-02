package ru.sonnyritm.app.core.tracking

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class SleepAggregationWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? SleepRhythmApp ?: return Result.failure()
        val settings = app.container.currentSettings()
        if (!settings.useAutomaticTracking) return Result.success()
        if (!app.container.usageTracker.hasAccess()) return Result.success()
        val result = app.container.usageTracker.detectLastNight(Instant.now(), settings.sleepLatencyMinutes)
        if (!result.hasReliableData) return Result.success()
        val existing = app.container.sleepRepository.getLastNight()
        if (existing?.date == result.date) return Result.success()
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
        app.container.sleepRepository.saveNight(night)
        if (result.confidence != SleepConfidence.NONE) {
            val hours = (result.estimatedSleepMinutes ?: 0) / 60
            val minutes = (result.estimatedSleepMinutes ?: 0) % 60
            NotificationHelper.summaryNotification(
                applicationContext,
                "Итоги ночи",
                "Приблизительно $hours ч $minutes мин отдыха. Откройте приложение, чтобы посмотреть детали.",
            )
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "sleep_aggregation"

        fun schedule(context: Context) {
            val now = ZonedDateTime.now()
            var next = now.withHour(10).withMinute(0).withSecond(0).withNano(0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val delay = Duration.between(now, next)
            val request = PeriodicWorkRequestBuilder<SleepAggregationWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delay)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
