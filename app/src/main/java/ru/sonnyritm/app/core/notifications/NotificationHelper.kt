package ru.sonnyritm.app.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ru.sonnyritm.app.MainActivity
import ru.sonnyritm.app.R
import ru.sonnyritm.app.core.alarm.AlarmActionReceiver
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.presentation.alarm.AlarmActiveActivity

object NotificationHelper {
    // A new id is required: Android keeps vibration settings of an existing
    // channel forever, so an upgraded install would keep vibrating otherwise.
    const val ALARM_CHANNEL = "alarm_channel_v2"
    private const val LEGACY_ALARM_CHANNEL = "alarm_channel"
    const val SLEEP_CHANNEL = "sleep_channel"
    const val ALARM_NOTIFICATION_ID = 7001
    const val SUMMARY_NOTIFICATION_ID = 7002

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        // The alarm sound is played by AlarmService, so the channel itself is
        // silent and never vibrates.
        val alarm = NotificationChannel(
            ALARM_CHANNEL,
            context.getString(R.string.alarm_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.alarm_channel_description)
            setBypassDnd(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            enableVibration(false)
            setVibrationPattern(null)
            setSound(null, null)
        }
        val sleep = NotificationChannel(
            SLEEP_CHANNEL,
            context.getString(R.string.sleep_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.sleep_channel_description)
            enableVibration(false)
            setVibrationPattern(null)
        }
        manager.createNotificationChannels(listOf(alarm, sleep))
        runCatching { manager.deleteNotificationChannel(LEGACY_ALARM_CHANNEL) }
    }

    fun alarmNotification(
        context: Context,
        alarm: Alarm,
        alarmVolumeMuted: Boolean = false,
    ): android.app.Notification {
        ensureChannels(context)
        val fullScreen = Intent(context, AlarmActiveActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("alarmId", alarm.id)
            putExtra("label", alarm.label)
            putExtra("soundKey", alarm.soundKey)
            putExtra("volume", alarm.volume)
            putExtra("gradual", alarm.gradual)
            putExtra("hour", alarm.hour)
            putExtra("minute", alarm.minute)
            putExtra("wakeMinutes", alarm.windowMinutes)
            putExtra("startFull", true)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
            putExtra("fullScreen", true)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            alarm.id.toInt() + 9000,
            fullScreen,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = Intent(context, AlarmActionReceiver::class.java).setAction(AlarmActionReceiver.ACTION_STOP)
        val stopPi = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt() + 100,
            stop,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val snooze = Intent(context, AlarmActionReceiver::class.java).setAction(AlarmActionReceiver.ACTION_SNOOZE)
            .putExtra("alarmId", alarm.id)
            .putExtra("snoozeMinutes", alarm.snoozeMinutes)
            .putExtra("wakeMinutes", alarm.windowMinutes)
        val snoozePi = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt() + 200,
            snooze,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(alarm.label.ifBlank { "Сонный Ритм" })
            .setContentText(
                if (alarmVolumeMuted) {
                    "Звук выключен в системе · включите громкость будильника"
                } else {
                    "Пора просыпаться · ${alarm.timeText}"
                }
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .addAction(0, "Отложить", snoozePi)
            .addAction(0, "Выключить", stopPi)
            .build()
    }

    fun summaryNotification(context: Context, title: String, text: String) {
        ensureChannels(context)
        val pi = PendingIntent.getActivity(
            context,
            8000,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, SLEEP_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        val canNotify = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        if (canNotify) {
            NotificationManagerCompat.from(context).notify(SUMMARY_NOTIFICATION_ID, notification)
        }
    }
}
