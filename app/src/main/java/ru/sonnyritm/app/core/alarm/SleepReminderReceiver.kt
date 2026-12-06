package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.Instant
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.SleepPlanCalculator

class SleepReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SleepReminder.ACTION_SHOW) return
        val bedtime = Instant.ofEpochMilli(intent.getLongExtra("bedtimeEpochMs", System.currentTimeMillis()))
        val minutesToBedtime = SleepPlanCalculator.minutesToBedtime(bedtime, Instant.now())
        NotificationHelper.sleepPlanReminder(
            context = context,
            title = "Пора готовиться ко сну",
            text = "Ориентировочно через ${minutesToBedtime} мин. Ответьте на «Я проснулся», когда действительно проснулись.",
        )
    }
}
