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
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "╨Э╨░╨╖╨░╨┤", tint = TextPrimary)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("╨а╨░╨╖╤А╨╡╤И╨╡╨╜╨╕╤П", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "╨Я╤А╨╕╨╗╨╛╨╢╨╡╨╜╨╕╤О ╨╜╤Г╨╢╨╜╤Л ╨╜╨╡ ╨▓╤Б╨╡ ╨┤╨╛╤Б╤В╤Г╨┐╤Л ╤Б╤А╨░╨╖╤Г. ╨Ю╨▒╤П╨╖╨░╤В╨╡╨╗╤М╨╜╤Л╨╡ ╨╛╤В╨╝╨╡╤З╨╡╨╜╤Л, ╨╛╤Б╤В╨░╨╗╤М╨╜╤Л╨╡ ╨╝╨╛╨╢╨╜╨╛ ╨▓╨║╨╗╤О╤З╨╕╤В╤М ╨┐╨╛╨╖╨╢╨╡ ╨▓ ╨╜╨░╤Б╤В╤А╨╛╨╣╨║╨░╤Е.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(20.dp))

            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PermissionTitle(
                        Icons.Rounded.QueryStats,
                        "╨б╤В╨░╤В╨╕╤Б╤В╨╕╨║╨░ ╨╕╤Б╨┐╨╛╨╗╤М╨╖╨╛╨▓╨░╨╜╨╕╤П ╤В╨╡╨╗╨╡╤Д╨╛╨╜╨░",
                        "╨Ю╨▒╤П╨╖╨░╤В╨╡╨╗╤М╨╜╨╛ ╨┤╨╗╤П ╨░╨▓╤В╨╛╨╝╨░╤В╨╕╤З╨╡╤Б╨║╨╛╨╣ ╨╛╤Ж╨╡╨╜╨║╨╕ ╤Б╨╜╨░",
                        state.permissions.usageAccess,
                    )
                    Text(
                        "╨а╨░╨╖╤А╨╡╤И╨╕ ╨┤╨╛╤Б╤В╤Г╨┐ ╨║ ╤Б╤В╨░╤В╨╕╤Б╤В╨╕╨║╨╡ ╨╕╤Б╨┐╨╛╨╗╤М╨╖╨╛╨▓╨░╨╜╨╕╤П ╤В╨╡╨╗╨╡╤Д╨╛╨╜╨░, ╤З╤В╨╛╨▒╤Л ╨б╨╛╨╜╨╜╤Л╨╣ ╨а╨╕╤В╨╝ ╨╝╨╛╨│ ╨░╨▓╤В╨╛╨╝╨░╤В╨╕╤З╨╡╤Б╨║╨╕ ╨╛╤Ж╨╡╨╜╨╕╨▓╨░╤В╤М ╨▓╤А╨╡╨╝╤П ╨╜╨╛╤З╨╜╨╛╨│╨╛ ╨╛╤В╨┤╤Л╤Е╨░. ╨Я╤А╨╕╨╗╨╛╨╢╨╡╨╜╨╕╨╡ ╤З╨╕╤В╨░╨╡╤В ╤В╨╛╨╗╤М╨║╨╛ ╤Б╨╛╨▒╤Л╤В╨╕╤П ╨▓╨║╨╗╤О╤З╨╡╨╜╨╕╤П ╨╕ ╨▓╤Л╨║╨╗╤О╤З╨╡╨╜╨╕╤П ╤Н╨║╤А╨░╨╜╨░.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    SecondaryButton("╨Ю╤В╨║╤А╤Л╤В╤М ╨╜╨░╤Б╤В╤А╨╛╨╣╨║╨╕ ╨┤╨╛╤Б╤В╤Г╨┐╨░", Modifier.fillMaxWidth()) {
                        runCatching { context.startActivity(PermissionHelper.usageAccessIntent(context)) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PermissionTitle(
                        Icons.Rounded.Alarm,
                        "╨в╨╛╤З╨╜╤Л╨╣ ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║",
                        "╨Ю╨▒╤П╨╖╨░╤В╨╡╨╗╤М╨╜╨╛ ╨┤╨╗╤П ╤Б╤А╨░╨▒╨░╤В╤Л╨▓╨░╨╜╨╕╤П ╨▓ ╨╖╨░╨┤╨░╨╜╨╜╨╛╨╡ ╨▓╤А╨╡╨╝╤П",
                        state.permissions.exactAlarms,
                    )
                    Text(
                        "Android 12+ ╤В╤А╨╡╨▒╤Г╨╡╤В ╨╛╤В╨┤╨╡╨╗╤М╨╜╨╛╨╡ ╤А╨░╨╖╤А╨╡╤И╨╡╨╜╨╕╨╡ ╨╜╨░ ╤В╨╛╤З╨╜╤Л╨╡ ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║╨╕. ╨С╨╡╨╖ ╨╜╨╡╨│╨╛ ╨▓╤А╨╡╨╝╤П ╨╝╨╛╨╢╨╡╤В ╤Б╨┤╨▓╨╕╨╜╤Г╤В╤М╤Б╤П ╤Б╨╕╤Б╤В╨╡╨╝╨╛╨╣.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    SecondaryButton("╨а╨░╨╖╤А╨╡╤И╨╕╤В╤М ╤В╨╛╤З╨╜╤Л╨╡ ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║╨╕", Modifier.fillMaxWidth()) {
                        runCatching { context.startActivity(PermissionHelper.exactAlarmIntent(context)) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PermissionTitle(
                        Icons.Rounded.Notifications,
                        "╨г╨▓╨╡╨┤╨╛╨╝╨╗╨╡╨╜╨╕╤П",
                        "╨Э╤Г╨╢╨╜╤Л ╨┤╨╗╤П ╤Н╨║╤А╨░╨╜╨░ ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║╨░ ╨╕ ╨╕╤В╨╛╨│╨╛╨▓ ╨╜╨╛╤З╨╕",
                        state.permissions.notifications,
                    )
                    SecondaryButton("╨а╨░╨╖╤А╨╡╤И╨╕╤В╤М ╤Г╨▓╨╡╨┤╨╛╨╝╨╗╨╡╨╜╨╕╤П", Modifier.fillMaxWidth()) {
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
                            "╨н╨║╤А╨░╨╜ ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║╨░ ╨┐╨╛╨▓╨╡╤А╤Е ╨▒╨╗╨╛╨║╨╕╤А╨╛╨▓╨║╨╕",
                            "╨Э╤Г╨╢╨╜╨╛, ╤З╤В╨╛╨▒╤Л ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║ ╤Б╨░╨╝ ╨╖╨░╨╢╨╕╨│╨░╨╗ ╤Н╨║╤А╨░╨╜",
                            state.permissions.fullScreenIntent,
                        )
                        Text(
                            "Android 14+ ╨╝╨╛╨╢╨╡╤В ╨╜╨╡ ╨╛╤В╨║╤А╤Л╨▓╨░╤В╤М ╨┐╨╛╨╗╨╜╨╛╤Н╨║╤А╨░╨╜╨╜╤Л╨╣ ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║ ╨▒╨╡╨╖ ╨╛╤В╨┤╨╡╨╗╤М╨╜╨╛╨│╨╛ ╨┤╨╛╤Б╤В╤Г╨┐╨░. ╨С╨╡╨╖ ╨╜╨╡╨│╨╛ ╤Б╨╕╨│╨╜╨░╨╗ ╨╕ ╤Н╨║╤А╨░╨╜ ╤А╨░╨▒╨╛╤В╨░╤О╤В, ╨╜╨╛ ╨┐╨╛╨▓╨╡╤А╤Е ╨▒╨╗╨╛╨║╨╕╤А╨╛╨▓╨║╨╕ ╨╝╨╛╨╢╨╡╤В ╨┐╨╛╤П╨▓╨╕╤В╤М╤Б╤П ╤В╨╛╨╗╤М╨║╨╛ ╤Г╨▓╨╡╨┤╨╛╨╝╨╗╨╡╨╜╨╕╨╡.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        SecondaryButton("╨а╨░╨╖╤А╨╡╤И╨╕╤В╤М ╤Н╨║╤А╨░╨╜ ╨▒╤Г╨┤╨╕╨╗╤М╨╜╨╕╨║╨░", Modifier.fillMaxWidth()) {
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
                                "╨Э╨╡╨╛╨▒╤П╨╖╨░╤В╨╡╨╗╤М╨╜╨╛. ╨Ш╨╝╨┐╨╛╤А╤В ╤Б╨╜╨░ ╤В╨╛╨╗╤М╨║╨╛ ╨╡╤Б╨╗╨╕ ╨╕╤Б╤В╨╛╤З╨╜╨╕╨║ ╨┤╨╡╨╣╤Б╤В╨▓╨╕╤В╨╡╨╗╤М╨╜╨╛ ╤Б╨╛╨┤╨╡╤А╨╢╨╕╤В ╨┤╨░╨╜╨╜╤Л╨╡.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "╨Э╨░╤Б╤В╤А╨╛╨╕╤В╤М ╨╝╨╛╨╢╨╜╨╛ ╨┐╨╛╨╖╨╢╨╡ ╨▓ ╨┐╤А╨╛╤Д╨╕╨╗╨╡.",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            PrimaryButton("╨Я╤А╨╛╨┤╨╛╨╗╨╢╨╕╤В╤М", Modifier.fillMaxWidth(), onClick = onContinue)
            Spacer(Modifier.height(12.dp))
            Text(
                "╨Х╤Б╨╗╨╕ ╨┤╨╛╤Б╤В╤Г╨┐ ╨║ ╤Б╤В╨░╤В╨╕╤Б╤В╨╕╨║╨╡ ╨╜╨╡ ╨┐╤А╨╡╨┤╨╛╤Б╤В╨░╨▓╨╗╨╡╨╜, ╨┐╤А╨╕╨╗╨╛╨╢╨╡╨╜╨╕╨╡ ╨┐╤А╨╡╨┤╨╗╨╛╨╢╨╕╤В ╤А╤Г╤З╨╜╨╛╨╣ ╤А╨╡╨╢╨╕╨╝ ╨╕ ╨╜╨╡ ╨▒╤Г╨┤╨╡╤В ╨┐╨╛╨║╨░╨╖╤Л╨▓╨░╤В╤М ╨▓╤Л╨╝╤Л╤И╨╗╨╡╨╜╨╜╤Л╨╡ ╨░╨▓╤В╨╛╨╝╨░╤В╨╕╤З╨╡╤Б╨║╨╕╨╡ ╨╕╨╖╨╝╨╡╤А╨╡╨╜╨╕╤П.",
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
            contentDescription = if (granted) "╨а╨░╨╖╤А╨╡╤И╨╡╨╜╨╛" else "╨Э╨╡ ╤А╨░╨╖╤А╨╡╤И╨╡╨╜╨╛",
            tint = if (granted) Success else AccentText,
        )
    }
}
