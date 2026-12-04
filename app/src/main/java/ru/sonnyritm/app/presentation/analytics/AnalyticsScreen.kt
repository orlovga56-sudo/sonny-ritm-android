package ru.sonnyritm.app.presentation.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.EmptyState
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.MetricTile
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.ScreenHeader
import ru.sonnyritm.app.core.design.Sky
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.design.formatMinutes
import ru.sonnyritm.app.core.design.formatShortDate
import ru.sonnyritm.app.presentation.AppUiState
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AnalyticsScreen(state: AppUiState, onHistory: () -> Unit) {
    var month by remember { mutableStateOf(false) }
    val stats = if (month) state.statsMonth else state.statsWeek
    val nights = remember(state.nights, month) {
        val days = if (month) 30 else 7
        state.nights.filter { it.date >= LocalDate.now().minusDays((days - 1).toLong()) }.reversed()
    }
    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(Modifier.statusBarsPadding()) {
                    ScreenHeader("Статистика", "Наблюдения, а не медицинский диагноз", trailing = {
                        IconButton(onClick = onHistory) {
                            Icon(Icons.Rounded.ChevronRight, "История", tint = TextSecondary)
                        }
                    })
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !month, onClick = { month = false }, label = { Text("Неделя") })
                    FilterChip(selected = month, onClick = { month = true }, label = { Text("Месяц") })
                }
            }
            if (stats.nights == 0) {
                item {
                    EmptyState(
                        "Пока нет статистики",
                        "Данные появятся после первой сохранённой ночи. Автоматический режим требует доступ к статистике использования.",
                        Icons.Rounded.Insights,
                    )
                }
            } else {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricTile(
                            "Средний сон",
                            formatMinutes(stats.avgSleepMinutes),
                            if (stats.nightsWithData > 0) "по ${stats.nightsWithData} ночам" else "нет данных о сне",
                            Modifier.weight(1f),
                            Violet,
                        )
                        MetricTile("Ночей", stats.nights.toString(), "в периоде", Modifier.weight(1f), Sky)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricTile("Среднее засыпание", clock(stats.avgBedMinutes), "по последним данным", Modifier.weight(1f), Sky)
                        MetricTile("Среднее пробуждение", clock(stats.avgWakeMinutes), null, Modifier.weight(1f), Orange)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricTile("Регулярность", stats.regularityMinutes?.let { "± $it мин" } ?: "—", "разброс времени сна", Modifier.weight(1f), Violet)
                        MetricTile("Пробуждения", stats.avgAwakenings?.let { "%.1f".format(it) } ?: "—", "в среднем за ночь", Modifier.weight(1f), Orange)
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text("Сон по ночам", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text("Столбцы — продолжительность сна там, где источник её передал. Ночи без стадий не выдаются за измеренный сон.", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            Spacer(Modifier.height(14.dp))
                            SleepBarChart(nights)
                        }
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text("Что важно помнить", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                            Spacer(Modifier.height(8.dp))
                            Bullet("Ночная неактивность экрана — не то же самое, что точная продолжительность сна.")
                            Bullet("Приложение не определяет стадии сна по данным телефона и не выдаёт их за медицинские измерения.")
                            Bullet("Самочувствие — субъективная оценка. Она используется только как дополнительный контекст.")
                            Bullet("Среднее время засыпания и пробуждения может смещаться из-за выходных.")
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
        }
    }
}

@Composable
private fun SleepBarChart(nights: List<ru.sonnyritm.app.domain.model.SleepNight>) {
    val maxMinutes = (nights.maxOfOrNull { it.estimatedSleepMinutes ?: 0 } ?: 0).coerceAtLeast(480)
    val formatter = DateTimeFormatter.ofPattern("d MMM", Locale("ru", "RU"))
    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(170.dp)
        ) {
            val gap = 8.dp.toPx()
            val labelSpace = 18.dp.toPx()
            val barWidth = ((size.width - gap * (nights.size + 1)) / nights.size.coerceAtLeast(1)).coerceAtLeast(6.dp.toPx())
            val chartHeight = size.height - labelSpace
            nights.forEachIndexed { index, night ->
                val value = night.estimatedSleepMinutes ?: 0
                val h = (value.toFloat() / maxMinutes * chartHeight).coerceAtLeast(2.dp.toPx())
                val x = gap + index * (barWidth + gap)
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Violet, Sky.copy(alpha = 0.7f))),
                    topLeft = Offset(x, chartHeight - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            nights.forEach { night ->
                Text(
                    night.date.format(formatter),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Box(
            Modifier
                .padding(top = 7.dp)
                .size(5.dp)
                .clip(RoundedCornerShape(50))
                .background(Violet)
        )
        Spacer(Modifier.width(9.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
    }
}

private fun clock(minutes: Int?): String {
    if (minutes == null) return "—"
    val m = ((minutes % 1440) + 1440) % 1440
    return "%02d:%02d".format(m / 60, m % 60)
}
