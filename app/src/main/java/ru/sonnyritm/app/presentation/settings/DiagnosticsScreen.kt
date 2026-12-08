package ru.sonnyritm.app.presentation.settings

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.BuildConfig
import ru.sonnyritm.app.core.alarm.AlarmReceiver
import ru.sonnyritm.app.core.alarm.AlarmService
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.ScreenHeader
import ru.sonnyritm.app.core.design.SecondaryButton
import ru.sonnyritm.app.core.design.Success
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.permissions.PermissionHelper
import ru.sonnyritm.app.domain.model.HealthAvailability
import ru.sonnyritm.app.presentation.AppUiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class DiagnosticItem(
    val title: String,
    val value: String,
    val ok: Boolean? = null,
)

/**
 * Read-only diagnostics. The report contains app/device versions, permission
 * states and alarm counts only: no name, no sleep dates, no backup URIs and no
 * keystore information, so it is safe to copy into a bug report.
 */
@Composable
fun DiagnosticsScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    val items = remember(state.permissions, state.settings, state.alarms, state.healthAvailability) {
        buildDiagnostics(context, state)
    }

    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(Modifier.statusBarsPadding()) {
                    ScreenHeader("Диагностика", "Только технические данные, без имени и истории сна")
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text(
                            "Проверка будильника и доступов",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))
                        items.forEach { item ->
                            DiagnosticRow(item)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton("Обновить", Modifier.weight(1f), icon = Icons.Rounded.Refresh) {
                                copied = false
                                onRefresh()
                            }
                            PrimaryButton("Копировать", Modifier.weight(1f)) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("Диагностика Сонного Ритма", formatReport(items))
                                )
                                copied = true
                            }
                        }
                        if (copied) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Отчёт скопирован. В нём нет личных данных.",
                                style = MaterialTheme.typography.labelMedium,
                                color = Success,
                            )
                        }
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("Что делать, если будильник не сработал", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "1. Разрешите точные будильники и уведомления.\n" +
                                "2. Отключите ограничения батареи для «Сонного Ритма».\n" +
                                "3. Проверьте, что громкость будильника не равна нулю и включён нужный звук.\n" +
                                "4. На некоторых устройствах (Xiaomi, Huawei, Samsung) нужно дополнительно " +
                                "разрешить автозапуск в фирменных настройках. Приложение не может сделать это автоматически.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
            item {
                SecondaryButton("Назад", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.ArrowBack, onClick = onBack)
            }
            item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
        }
    }
}

@Composable
private fun DiagnosticRow(item: DiagnosticItem) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text(
            if (item.ok == true) "✓" else if (item.ok == false) "!" else "•",
            color = when (item.ok) {
                true -> Success
                false -> Orange
                null -> TextSecondary
            },
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.size(8.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(item.value, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        }
    }
}

private fun buildDiagnostics(context: Context, state: AppUiState): List<DiagnosticItem> {
    val permissions = PermissionHelper.state(context)
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val exact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        alarmManager.canScheduleExactAlarms()
    } else {
        true
    }
    val batteryUnrestricted = powerManager.isIgnoringBatteryOptimizations(context.packageName)
    val notificationsEnabled = notificationManager.areNotificationsEnabled()
    val alarmInfo = alarmDiagnostics(state.alarms, Instant.now())
    val next = alarmInfo.nextTrigger
    val formatter = DateTimeFormatter.ofPattern("dd.MM, HH:mm")
    val zone = ZoneId.systemDefault()
    val enabledAlarms = alarmInfo.enabledCount
    val smartWakeScheduled = alarmInfo.smartWakeConfigured
    val enabledAlarmList = alarmInfo.enabledAlarms
    // Only an enabled alarm can own a meaningful PendingIntent. A disabled
    // record may still have an old token; reporting it as an active alarm would
    // be misleading.
    val pendingAlarmExists = enabledAlarmList.any { alarm ->
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE).apply {
            putExtra("alarmId", alarm.id)
            putExtra("scheduleRevision", alarm.scheduleRevision)
        }
        PendingIntent.getBroadcast(
            context,
            alarm.id.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) != null
    }
    val pendingWakeExists = enabledAlarmList.any { alarm ->
        if (!alarm.gradual || alarm.windowMinutes <= 0) return@any false
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_WAKE).apply {
            putExtra("alarmId", alarm.id)
            putExtra("scheduleRevision", alarm.scheduleRevision)
        }
        PendingIntent.getBroadcast(
            context,
            alarm.id.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) != null
    }

    return listOf(
        DiagnosticItem("Версия приложения", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"),
        DiagnosticItem(
            "Полноэкранные уведомления",
            if (permissions.fullScreenIntent) {
                "Разрешены"
            } else {
                "Не разрешены — экран может открываться только после разблокировки"
            },
            permissions.fullScreenIntent,
        ),
        DiagnosticItem("Android", "API ${Build.VERSION.SDK_INT} · ${Build.VERSION.RELEASE}"),
        DiagnosticItem("Устройство", "${Build.MANUFACTURER} ${Build.MODEL}"),
        DiagnosticItem("Часовой пояс", zone.id),
        DiagnosticItem(
            "Точные будильники",
            if (exact) "Разрешены" else "Не разрешены — время может сдвигаться",
            exact,
        ),
        DiagnosticItem(
            "Уведомления",
            if (notificationsEnabled) "Разрешены" else "Выключены — сигнал и кнопки могут не появиться",
            notificationsEnabled,
        ),
        DiagnosticItem(
            "Статистика использования",
            if (permissions.usageAccess) "Доступ есть" else "Нет доступа — доступен только ручной режим",
            permissions.usageAccess,
        ),
        DiagnosticItem(
            "Ограничения батареи",
            if (batteryUnrestricted) "Приложение не ограничено" else "Есть ограничения — разрешите фоновую работу",
            batteryUnrestricted,
        ),
        DiagnosticItem(
            "Активный сигнал",
            if (AlarmService.isRunning) "Звучит сейчас" else "Не звучит",
            if (AlarmService.isRunning) null else true,
        ),
        DiagnosticItem("Включённых будильников", enabledAlarms.toString(), enabledAlarms > 0),
        DiagnosticItem(
            "Следующий будильник",
            next?.atZone(zone)?.format(formatter) ?: "Нет запланированного",
            next != null,
        ),
        DiagnosticItem(
            "Health Connect доступность",
            when (state.healthAvailability) {
                HealthAvailability.AVAILABLE -> "Доступен"
                HealthAvailability.UPDATE_REQUIRED -> "Требуется обновление"
                HealthAvailability.NOT_INSTALLED -> "Не установлен"
                HealthAvailability.ERROR -> "Ошибка проверки"
            },
            state.healthAvailability == HealthAvailability.AVAILABLE,
        ),
        DiagnosticItem(
            "Health Connect разрешение на сон",
            when {
                state.healthAvailability != HealthAvailability.AVAILABLE -> "Недоступно: ${state.healthAvailability}"
                state.healthSleepPermissionGranted -> "Разрешено"
                else -> "Не выдано — импорт отключён"
            },
            state.healthAvailability == HealthAvailability.AVAILABLE && state.healthSleepPermissionGranted,
        ),
        DiagnosticItem(
            "Smart Wake (расчёт приложения)",
            if (smartWakeScheduled) "Окно рассчитано по настройкам включённого будильника" else "Не настроен",
            null,
        ),
        DiagnosticItem(
            "Smart Wake PendingIntent (токен)",
            if (pendingWakeExists) "Токен существует для включённого будильника" else "Токен не найден",
            null,
        ),
        DiagnosticItem(
            "Smart Wake: системное событие",
            "Невозможно проверить публичным API — подтверждается только реальным срабатыванием",
            null,
        ),
        DiagnosticItem(
            "PendingIntent основного сигнала (токен)",
            if (pendingAlarmExists) {
                "Токен существует для включённого будильника; это не подтверждает регистрацию в AlarmManager"
            } else {
                "Токен не найден — пересоберите расписание"
            },
            null,
        ),
        DiagnosticItem(
            "Основной сигнал: системное событие",
            "Невозможно проверить публичным API — подтверждается только реальным срабатыванием",
            null,
        ),
        DiagnosticItem(
            "Автоматическое отслеживание",
            if (state.settings.useAutomaticTracking) "Включено" else "Выключено",
            null,
        ),
        DiagnosticItem(
            "Точность автотрекинга",
            "Оценка по событиям экрана, не медицинское измерение фаз сна",
            null,
        ),
        DiagnosticItem(
            "Журнал событий сигнала",
            state.fireEvents.joinToString("; ") { event ->
                "${event.eventKey} → ${event.state}" +
                    (event.lastError?.let { " (ошибка: $it)" } ?: "")
            }.ifBlank { "Нет записанных событий" },
            null,
        ),
    )
}

internal fun formatReport(items: List<DiagnosticItem>): String = buildString {
    appendLine("Сонный Ритм — диагностический отчёт")
    items.forEach { item ->
        append(item.title)
        append(": ")
        appendLine(item.value)
    }
    appendLine("Личные данные, история сна и резервные копии в отчёт не включены.")
}
