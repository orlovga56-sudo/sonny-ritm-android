package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.SleepPlanCalculator
import java.time.Instant

class SleepReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SleepReminder.ACTION_SHOW) return
        val bedtimeMs = intent.getLongExtra(SleepReminder.EXTRA_BEDTIME_EPOCH_MS, 0L)
        if (bedtimeMs <= 0L) {
            Log.w("SleepReminderReceiver", "Reminder fired without a bedtime extra; ignoring")
            return
        }
        val bedtime = Instant.ofEpochMilli(bedtimeMs)
        val minutesToBedtime = SleepPlanCalculator.minutesToBedtime(bedtime, Instant.now())
        NotificationHelper.sleepPlanReminder(
            context = context,
            title = "Пора готовиться ко сну",
            text = if (minutesToBedtime > 0) {
                "До отхода ко сну ориентировочно $minutesToBedtime мин."
            } else {
                "Время отхода ко сну уже наступило."
            },
        )
        // The reminder is one-shot: plan the next suitable evening right away
        // so the feature does not stay dead until the app is opened again.
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                EveningReminderRestorer.restore(context)
            } finally {
                pending.finish()
            }
        }
    }
}
