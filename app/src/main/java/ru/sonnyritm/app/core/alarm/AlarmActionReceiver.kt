package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.AlarmMath

class AlarmActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_STOP = "ru.sonnyritm.app.ALARM_ACTION_STOP"
        const val ACTION_SNOOZE = "ru.sonnyritm.app.ALARM_ACTION_SNOOZE"
        private const val TAG = "AlarmActionReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SleepRhythmApp
        val id = intent.getLongExtra("alarmId", -1L)
        if (intent.action == ACTION_STOP) {
            stopRingingSession(context, id)
            return
        }
        if (intent.action == ACTION_SNOOZE) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val alarm = app.container.alarmRepository.getAlarm(id)
                    if (alarm == null) {
                        Log.w(TAG, "Snooze ignored: alarm $id no longer exists")
                    } else if (!intent.hasExtra("scheduleRevision") ||
                        AlarmMath.isEventStale(intent.getLongExtra("scheduleRevision", -1L), alarm)
                    ) {
                        Log.w(TAG, "Snooze ignored: notification belongs to an older schedule")
                    } else {
                        app.container.alarmScheduler.scheduleSnooze(
                            alarm,
                            intent.getIntExtra("snoozeMinutes", alarm.snoozeMinutes),
                        )
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Snooze failed", e)
                } finally {
                    stopRingingSession(context, id)
                    pending.finish()
                }
            }
        }
    }

    /**
     * Stops playback only when [alarmId] is the alarm that is ringing right
     * now. A notification created for an earlier alarm (or for the self-check)
     * must never silence a newer alarm, and must not hide that alarm's
     * notification either. A leftover notification is removed only when nothing
     * is ringing at all.
     */
    private fun stopRingingSession(context: Context, alarmId: Long) {
        val ringingId = AlarmService.currentAlarmId
        when {
            alarmId > 0L && AlarmService.isRunning &&
                (ringingId == alarmId || AlarmService.isQueuedAlarm(alarmId)) ->
                context.startService(Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_STOP).putExtra("alarmId", alarmId))
            AlarmService.isRunning ->
                Log.d(TAG, "Stop ignored: alarm $alarmId is not the ringing session ($ringingId)")
            else ->
                NotificationManagerCompat.from(context).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
        }
    }
}
