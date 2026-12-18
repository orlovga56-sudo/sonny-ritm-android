package ru.sonnyritm.app.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ru.sonnyritm.app.MainActivity
import ru.sonnyritm.app.R
import ru.sonnyritm.app.core.alarm.AlarmActionReceiver
import ru.sonnyritm.app.core.alarm.AlarmService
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
        fullScreen: Boolean = true,
        /** True for the quiet Smart Wake ramp: full-screen UI, but stop-only. */
        quietWake: Boolean = false,
        /** True for the user-initiated «Проверить будильник» check (id -1). */
        selfCheck: Boolean = false,
        soundFallback: Boolean = false,
        /** True when the service is foreground but no melody could be played. */
        soundFailed: Boolean = false,
    ): android.app.Notification {
        ensureChannels(context)
        val fullScreenIntent = Intent(context, AlarmActiveActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("alarmId", alarm.id)
            putExtra("label", alarm.label)
            putExtra("soundKey", alarm.soundKey)
            putExtra("volume", alarm.volume)
            putExtra("louder", alarm.louder)
            putExtra("gradual", alarm.gradual)
            putExtra("hour", alarm.hour)
            putExtra("minute", alarm.minute)
            putExtra("wakeMinutes", alarm.windowMinutes)
            putExtra("quietWake", quietWake)
            putExtra("startFull", fullScreen && !quietWake)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
            putExtra("scheduleRevision", alarm.scheduleRevision)
            putExtra("fullScreen", fullScreen)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            alarm.id.toInt() + 9000,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // The alarm id travels with every action so a late tap on an old
        // notification can never stop or snooze a different, newer alarm.
        val stop = Intent(context, AlarmActionReceiver::class.java).setAction(AlarmActionReceiver.ACTION_STOP)
            .putExtra("alarmId", alarm.id)
        val stopPi = PendingIntent.getService(
            context,
            alarm.id.toInt() + 100,
            stop,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // The self-check is cancelled through the service itself: a plain
        // startService from a notification tap would be refused in the
        // background, while a PendingIntent delivered by the system is not.
        val cancelCheckPi = PendingIntent.getService(
            context,
            alarm.id.toInt() + 300,
            Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_CANCEL_TEST),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val snooze = Intent(context, AlarmActionReceiver::class.java).setAction(AlarmActionReceiver.ACTION_SNOOZE)
            .putExtra("alarmId", alarm.id)
            .putExtra("snoozeMinutes", alarm.snoozeMinutes)
            .putExtra("wakeMinutes", alarm.windowMinutes)
            .putExtra("scheduleRevision", alarm.scheduleRevision)
        val snoozePi = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt() + 200,
            snooze,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(alarm.label.ifBlank { "Сонный Ритм" })
            .setContentText(
                when {
                    selfCheck -> "Идёт проверка звука · остановится автоматически"
                    alarmVolumeMuted -> "Звук выключен в системе · включите громкость будильника"
                    soundFailed -> "Будильник сработал, но звук запустить не удалось · откройте приложение"
                    soundFallback -> "Мелодия недоступна · играет встроенный «Рассвет»"
                    quietWake -> "Тихое пробуждение уже началось · основной будильник в ${alarm.timeText}"
                    fullScreen -> "Пора просыпаться · ${alarm.timeText}"
                    else -> "Тихое пробуждение уже началось · основной будильник в ${alarm.timeText}"
                }
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPi)
        // Snoozing the soft ramp would leave the main alarm scheduled as well
        // and could ring twice. During Smart Wake the screen opens over the
        // keyguard, but only the sound can be stopped; the main alarm still
        // fires at its own time.
        if (selfCheck) {
            builder.addAction(0, "Остановить проверку", cancelCheckPi)
        } else {
            if (fullScreen) {
                builder.setFullScreenIntent(fullScreenPi, true)
            }
            if (fullScreen && !quietWake) {
                builder.addAction(0, "Отложить", snoozePi)
                builder.addAction(0, "Выключить", stopPi)
            } else {
                builder.addAction(0, "Остановить звук", stopPi)
            }
        }
        return builder.build()
    }

    /**
     * Last-resort message when neither `startForegroundService` nor
     * `startService` was accepted for a fired alarm. Without it the user would
     * simply oversleep with no trace of the failure.
     */
    fun alarmStartFailedNotification(context: Context, alarm: Alarm) {
        ensureChannels(context)
        val pi = PendingIntent.getActivity(
            context,
            alarm.id.toInt() + 9500,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(alarm.label.ifBlank { "Сонный Ритм" })
            .setContentText("Будильник на ${alarm.timeText} сработал, но система не позволила запустить звук. Откройте приложение.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Будильник на ${alarm.timeText} сработал, но система не позволила запустить звук. " +
                        "Откройте приложение и проверьте разрешения (точные будильники, уведомления, автозапуск).",
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        // The permission check must stay inline in the posting function: lint
        // only recognises it next to the notify() call.
        val canNotify = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        if (canNotify) {
            NotificationManagerCompat.from(context).notify(ALARM_START_FAILED_NOTIFICATION_ID, notification)
        } else {
            Log.w("NotificationHelper", "Alarm start failure could not be shown: notifications are disabled")
        }
    }

    const val ALARM_START_FAILED_NOTIFICATION_ID = 7004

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

    fun sleepPlanReminder(context: Context, title: String, text: String) {
        ensureChannels(context)
        val pi = PendingIntent.getActivity(
            context,
            8100,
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
            NotificationManagerCompat.from(context).notify(SLEEP_REMINDER_NOTIFICATION_ID, notification)
        }
    }

    const val SLEEP_REMINDER_NOTIFICATION_ID = 7003
}
