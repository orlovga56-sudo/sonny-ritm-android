package ru.sonnyritm.app.presentation.sleep

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ru.sonnyritm.app.core.design.AccentText
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.SecondaryButton
import ru.sonnyritm.app.core.design.SectionTitle
import ru.sonnyritm.app.core.design.Success
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.permissions.PermissionHelper
import ru.sonnyritm.app.presentation.AppUiState

@Composable
fun PermissionsScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onContinue: () -> Unit,
) {
    val context = LocalContext.current
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onRefresh()
    }
    LifecycleResumeEffect(Unit) {
        onRefresh()
        onPauseOrDispose { }
    }
    AppBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад", tint = TextPrimary)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Разрешения", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Приложению нужны не все доступы сразу. Обязательные отмечены, остальные можно включить позже в настройках.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(20.dp))

            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PermissionTitle(
                        Icons.Rounded.QueryStats,
                        "Статистика использования телефона",
                        "Обязательно для автоматической оценки сна",
                        state.permissions.usageAccess,
                    )
                    Text(
                        "Разреши доступ к статистике использования телефона, чтобы Сонный Ритм мог автоматически оценивать время ночного отдыха. Приложение читает только события включения и выключения экрана.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    SecondaryButton("Открыть настройки доступа", Modifier.fillMaxWidth()) {
                        runCatching { context.startActivity(PermissionHelper.usageAccessIntent(context)) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PermissionTitle(
                        Icons.Rounded.Alarm,
                        "Точный будильник",
                        "Обязательно для срабатывания в заданное время",
                        state.permissions.exactAlarms,
                    )
                    Text(
                        "Android 12+ требует отдельное разрешение на точные будильники. Без него время может сдвинуться системой.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    SecondaryButton("Разрешить точные будильники", Modifier.fillMaxWidth()) {
                        runCatching { context.startActivity(PermissionHelper.exactAlarmIntent(context)) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PermissionTitle(
                        Icons.Rounded.Notifications,
                        "Уведомления",
                        "Нужны для экрана будильника и итогов ночи",
                        state.permissions.notifications,
                    )
                    SecondaryButton("Разрешить уведомления", Modifier.fillMaxWidth()) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            runCatching { context.startActivity(PermissionHelper.notificationIntent(context)) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        PermissionTitle(
                            Icons.Rounded.Fullscreen,
                            "Экран будильника поверх блокировки",
                            "Нужно, чтобы будильник сам зажигал экран",
                            state.permissions.fullScreenIntent,
                        )
                        Text(
                            "Android 14+ может не открывать полноэкранный будильник без отдельного доступа. Без него сигнал и экран работают, но поверх блокировки может появиться только уведомление.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        SecondaryButton("Разрешить экран будильника", Modifier.fillMaxWidth()) {
                            runCatching { context.startActivity(PermissionHelper.fullScreenIntentIntent(context)) }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Favorite, null, tint = Violet, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Health Connect", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "Необязательно. Импорт сна только если источник действительно содержит данные.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Настроить можно позже в профиле.",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            PrimaryButton("Продолжить", Modifier.fillMaxWidth(), onClick = onContinue)
            Spacer(Modifier.height(12.dp))
            Text(
                "Если доступ к статистике не предоставлен, приложение предложит ручной режим и не будет показывать вымышленные автоматические измерения.",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PermissionTitle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Violet, modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        }
        Icon(
            if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = if (granted) "Разрешено" else "Не разрешено",
            tint = if (granted) Success else AccentText,
        )
    }
}
