package ru.sonnyritm.app.core.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.concurrent.TimeUnit

/**
 * One-shot evening reminder that the user can enable in the sleep plan. It is
 * scheduled with the system inexact-alarm window (no exact permission needed) and
 * cancelled when the plan changes or when the user disables the reminder.
 */
object SleepReminder {
    const val ACTION_SHOW = "ru.sonnyritm.app.SLEEP_REMINDER_SHOW"
    private const val REQUEST_CODE = 7003

    fun schedule(context: Context, atEpochMs: Long) {
        val intent = Intent(context, SleepReminderReceiver::class.java).setAction(ACTION_SHOW)
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val manager = context.getSystemService(AlarmManager::class.java) as AlarmManager
        runCatching {
            manager.set(
                AlarmManager.ELAPSED_REALTIME,
                atEpochMs,
                pending,
            )
        }
    }

    fun cancel(context: Context) {
        val intent = Intent(context, SleepReminderReceiver::class.java).setAction(ACTION_SHOW)
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val manager = context.getSystemService(AlarmManager::class.java) as AlarmManager
        runCatching { manager.cancel(pending) }
    }

    fun scheduleTonight(context: Context, bedtimeEpochMs: Long, minutesBeforeSleep: Int) {
        val trigger = bedtimeEpochMs - TimeUnit.MINUTES.toMillis(minutesBeforeSleep.toLong())
        if (trigger > System.currentTimeMillis()) schedule(context, trigger)
    }
}
