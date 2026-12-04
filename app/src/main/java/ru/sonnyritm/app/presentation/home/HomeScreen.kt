package ru.sonnyritm.app.presentation.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.CardNavyLight
import ru.sonnyritm.app.core.design.DeepNavy
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.InfoLine
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.Pill
import ru.sonnyritm.app.core.design.SectionTitle
import ru.sonnyritm.app.core.design.Sky
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.design.formatClock
import ru.sonnyritm.app.core.design.formatDate
import ru.sonnyritm.app.core.design.formatMinutes
import ru.sonnyritm.app.presentation.AppUiState
import ru.sonnyritm.app.presentation.explanation
import ru.sonnyritm.app.presentation.label
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    state: AppUiState,
    onOpenMorning: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenAlarm: () -> Unit,
    onOpenRecommendations: () -> Unit,
    onRefresh: () -> Unit,
) {
    val night = state.lastNight
    val greeting = when (LocalTime.now().hour) {
        in 5..11 -> "Доброе утро"
        in 12..17 -> "Добрый день"
        else -> "Добрый вечер"
    }
    AppBackground {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(Modifier.statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(greeting, style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                            Text(
                                state.settings.displayName.ifBlank { "Сонный Ритм" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onRefresh) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Обновить", tint = TextSecondary)
                            }
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Violet.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Bedtime, null, tint = Violet, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(formatDate(LocalDate.now()), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }

            item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(30.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF2A2450), Color(0xFF18234A), Color(0xFF102B3E))
                            )
                        )
                        .padding(22.dp)
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                            Column {
                                Text("ПРОШЛАЯ НОЧЬ", style = MaterialTheme.typography.labelMedium, color = TextSecondary, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                if (night?.estimatedSleepMinutes != null) {
                                    Text(
                                        formatMinutes(night.estimatedSleepMinutes),
                                        style = MaterialTheme.typography.displayMedium,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        "продолжительность сна · ${night.dataQuality.label()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary,
                                    )
                                } else if (night != null && night.inBedMinutes > 0) {
                                    Text(
                                        formatMinutes(night.inBedMinutes),
                                        style = MaterialTheme.typography.displayMedium,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        "время в постели · продолжительность сна неизвестна",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Orange,
                                    )
                                } else {
                                    Text("Нет точных данных", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                                    Text(
                                        "Используйте автоматический или ручной режим",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
                            }
                            if (night != null) {
                                Pill(
                                    when {
                                        night.confidence.name == "MEDIUM" -> "оценка"
                                        night.confidence.name == "LOW" -> "мало данных"
                                        else -> "нет данных"
                                    },
                                    if (night.confidence.name == "MEDIUM") Sky else Orange,
                                )
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            NightMini("Засыпание", formatClock(night?.bedTime), Icons.Rounded.Bedtime, Violet)
                            NightMini("Пробуждение", formatClock(night?.wakeTime), Icons.Rounded.WbSunny, Orange)
                            NightMini("Пробуждения", night?.awakenings?.toString() ?: "—", Icons.Rounded.LightMode, Sky)
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.07f))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = Orange, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(
                                night?.dataQuality?.explanation()
                                    ?: "Показатели приблизительные: выключенный экран не всегда означает сон.",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAction("Утро", Icons.Rounded.WbSunny, Orange, Modifier.weight(1f), onOpenMorning)
                    QuickAction("Сон", Icons.Rounded.Bedtime, Violet, Modifier.weight(1f), onOpenSleep)
                    QuickAction("Будильник", Icons.Rounded.Alarm, Sky, Modifier.weight(1f), onOpenAlarm)
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Sky.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Alarm, null, tint = Sky, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Следующий будильник", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            Text(
                                state.nextAlarm?.let { formatClock(it) } ?: "Не задан",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                            )
                            Text(
                                if (state.permissions.exactAlarms) "Точное срабатывание разрешено" else "Разрешите точные будильники",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.permissions.exactAlarms) TextSecondary else Orange,
                            )
                        }
                        IconButton(onClick = onOpenAlarm) {
                            Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary)
                        }
                    }
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("Рекомендация")
                            IconButton(onClick = onOpenRecommendations) {
                                Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary)
                            }
                        }
                        val rec = state.recommendations.firstOrNull()
                        if (rec != null) {
                            Text(rec.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                rec.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text("Рекомендации появятся после нескольких ночей.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                    }
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth(), color = CardNavyLight.copy(alpha = 0.55f)) {
                    Column {
                        InfoLine("Средний сон за 7 дней", formatMinutes(state.statsWeek.avgSleepMinutes))
                        Spacer(Modifier.height(8.dp))
                        InfoLine("Среднее засыпание", formatTimeOfDay(state.statsWeek.avgBedMinutes))
                        Spacer(Modifier.height(8.dp))
                        InfoLine("Регулярность", state.statsWeek.regularityMinutes?.let { "± $it мин" } ?: "—", Violet)
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp).navigationBarsPadding()) }
        }
    }
}

@Composable
private fun NightMini(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        }
        Spacer(Modifier.height(3.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
    }
}

@Composable
private fun QuickAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .background(Color.White.copy(alpha = 0.055f))
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(7.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
    }
}

private fun formatTimeOfDay(minutes: Int?): String {
    if (minutes == null) return "—"
    val m = ((minutes % 1440) + 1440) % 1440
    return "%02d:%02d".format(m / 60, m % 60)
}
