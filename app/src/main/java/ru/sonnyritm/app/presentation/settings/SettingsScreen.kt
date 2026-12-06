package ru.sonnyritm.app.presentation.settings

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import ru.sonnyritm.app.BuildConfig
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.ScreenHeader
import ru.sonnyritm.app.core.design.SecondaryButton
import ru.sonnyritm.app.core.design.SettingRow
import ru.sonnyritm.app.core.design.Success
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.permissions.PermissionHelper
import ru.sonnyritm.app.data.healthconnect.HealthConnectManager
import ru.sonnyritm.app.domain.model.HealthAvailability
import ru.sonnyritm.app.presentation.AppUiState
import ru.sonnyritm.app.presentation.MainViewModel
import java.time.LocalDate

@Composable
fun SettingsScreen(
    state: AppUiState,
    viewModel: MainViewModel,
    onPermissions: () -> Unit,
    onHistory: () -> Unit,
    onRecommendations: () -> Unit,
    onDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    var name by remember(state.settings.displayName) { mutableStateOf(state.settings.displayName) }
    var latency by remember(state.settings.sleepLatencyMinutes) { mutableStateOf(state.settings.sleepLatencyMinutes.toFloat()) }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refreshPermissions()
    }
    val healthLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.isNotEmpty()) viewModel.importHealth() else viewModel.refreshHealth()
    }
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingRestore = uri
    }

    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(Modifier.statusBarsPadding()) {
                    ScreenHeader("Профиль", "Настройки и доступы")
                }
            }
            if (state.startupBlockedMessage != null) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text(
                                "Незавершённое восстановление данных",
                                style = MaterialTheme.typography.titleMedium,
                                color = Orange,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "${state.startupBlockedMessage}. Новые записи приостановлены, журнал сохранён. " +
                                    "Проверьте свободное место и повторите безопасное восстановление.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(10.dp))
                            PrimaryButton(
                                if (state.busy) "Повторяем…" else "Повторить восстановление",
                                Modifier.fillMaxWidth(),
                                enabled = !state.busy,
                            ) {
                                viewModel.retryStartupRecovery()
                            }
                        }
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Person, null, tint = Violet, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.size(10.dp))
                            Text("Как вас называть", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it.take(40) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Имя или никнейм") },
                            singleLine = true,
                        )
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton("Сохранить имя", Modifier.fillMaxWidth()) { viewModel.setName(name) }
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("Доступы", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        PermissionRow(
                            Icons.Rounded.QueryStats,
                            "Статистика использования",
                            state.permissions.usageAccess,
                            onPermissions,
                        )
                        PermissionRow(
                            Icons.Rounded.Alarm,
                            "Точные будильники",
                            state.permissions.exactAlarms,
                            onPermissions,
                        )
                        PermissionRow(
                            Icons.Rounded.Notifications,
                            "Уведомления",
                            state.permissions.notifications,
                        ) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                runCatching { context.startActivity(PermissionHelper.notificationIntent(context)) }
                            }
                        }
                        SettingRow(
                            "Энергосбережение",
                            "Система может ограничивать фоновую работу",
                            Icons.Rounded.BatterySaver,
                            onClick = {},
                            trailing = {
                                SecondaryButton("Настройки") {
                                    runCatching { context.startActivity(PermissionHelper.batteryIntent(context)) }
                                }
                            },
                        )
                    }
                }
            }
            item {
                AlarmSoundDefaultsCard(
                    soundKey = state.settings.alarmDefaultSoundKey,
                    volume = state.settings.alarmDefaultVolume,
                    louder = state.settings.alarmDefaultLouder,
                    fallbackSoundKey = state.settings.alarmDefaultFallbackSoundKey,
                    onSave = { key, fallbackKey, volume, louder ->
                        viewModel.setAlarmDefaults(key, volume, louder)
                        // The fallback is stored with the same global default
                        // record; the view model persists the full triplet.
                        viewModel.setAlarmDefaultFallback(fallbackKey)
                    },
                )
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("Автоматическое отслеживание", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        SettingRow(
                            "Использовать события экрана",
                            if (state.permissions.usageAccess) "Доступ предоставлен" else "Без доступа будет ручной режим",
                            Icons.Rounded.QueryStats,
                            trailing = {
                                Switch(
                                    checked = state.settings.useAutomaticTracking,
                                    onCheckedChange = { viewModel.setAutomaticTracking(it) },
                                )
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Задержка засыпания: ${latency.toInt()} мин. Это поправка, а не точное измерение.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Slider(
                            value = latency,
                            onValueChange = { latency = it },
                            onValueChangeFinished = { viewModel.setLatency(latency.toInt()) },
                            valueRange = 0f..60f,
                            steps = 11,
                        )
                        SettingRow(
                            "Подростковый режим",
                            "Добавит рекомендацию 8–10 часов сна",
                            Icons.Rounded.AutoAwesome,
                            trailing = {
                                Switch(
                                    checked = state.settings.teenMode,
                                    onCheckedChange = { viewModel.setTeenMode(it) },
                                )
                            },
                        )
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Favorite, null, tint = ColorHealth, modifier = Modifier.size(23.dp))
                            Spacer(Modifier.size(10.dp))
                            Text("Health Connect", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when (state.healthAvailability) {
                                HealthAvailability.AVAILABLE -> "Доступно. Импорт только при вашем разрешении и только реальных записей сна."
                                HealthAvailability.UPDATE_REQUIRED -> "Требуется обновление приложения Health Connect."
                                HealthAvailability.NOT_INSTALLED -> "Health Connect не установлен на этом устройстве."
                                HealthAvailability.ERROR -> "Не удалось проверить Health Connect."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton(
                            if (state.busy) "Импортируем…" else "Импортировать прошлую ночь",
                            Modifier.fillMaxWidth(),
                            enabled = state.healthAvailability == HealthAvailability.AVAILABLE && !state.busy,
                        ) {
                            healthLauncher.launch(setOf(HealthConnectManager.sleepPermission))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Источник данных будет указан в истории. Health Connect не используется для решения о времени пробуждения.",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Shield, null, tint = Success, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.size(10.dp))
                            Text("Резервная копия", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Экспорт в JSON: история сна, будильники, самочувствие и настройки. Файл создаётся локально, без сервера и аккаунта.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(10.dp))
                        SecondaryButton("Экспортировать данные", Modifier.fillMaxWidth(), icon = Icons.Rounded.CloudUpload) {
                            exportLauncher.launch("sleep-rhythm-backup-${LocalDate.now()}.json")
                        }
                        Spacer(Modifier.height(8.dp))
                        SecondaryButton("Восстановить из файла", Modifier.fillMaxWidth(), icon = Icons.Rounded.CloudDownload) {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Перед восстановлением файл проверяется. Дубликаты пропускаются, поэтому повторный импорт безопасен.",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        SettingRow(
                            "История сна",
                            "${state.nights.size} записей",
                            Icons.Rounded.History,
                            onClick = onHistory,
                            trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary) },
                        )
                        SettingRow(
                            "Рекомендации",
                            "Основаны на ваших данных",
                            Icons.Rounded.AutoAwesome,
                            onClick = onRecommendations,
                            trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary) },
                        )
                        SettingRow(
                            "Диагностика",
                            "Версии, разрешения и состояние будильников",
                            Icons.Rounded.Info,
                            onClick = onDiagnostics,
                            trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary) },
                        )
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Shield, null, tint = Success, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.size(10.dp))
                            Text("Приватность", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Данные сна, будильники и самочувствие хранятся локально в Room и DataStore. Приложение не отправляет их на сервер и не записывает микрофон.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Rounded.Info, null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.size(5.dp))
                    Text("Сонный Ритм ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }
            item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
        }
    }
    val restoreUri = pendingRestore
    if (restoreUri != null) {
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Восстановить данные?") },
            text = {
                Text(
                    "Записи из файла будут добавлены. Существующие ночи, будильники и самочувствие с теми же датами останутся без изменений — дубликаты не создаются. Настройки профиля будут обновлены данными из файла."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    viewModel.importBackup(restoreUri)
                }) { Text("Восстановить") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Отмена") }
            },
        )
    }
}

private val ColorHealth = androidx.compose.ui.graphics.Color(0xFFFCA5A5)

@Composable
private fun PermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    SettingRow(
        title,
        if (granted) "Разрешено" else "Не разрешено — нажмите, чтобы открыть настройки",
        icon,
        onClick = onClick,
        trailing = {
            Text(
                if (granted) "✓" else "→",
                color = if (granted) Success else Orange,
                style = MaterialTheme.typography.titleMedium,
            )
        },
    )
}
