package ru.sonnyritm.app.presentation.home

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.InfoLine
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.design.formatClock
import ru.sonnyritm.app.core.design.formatDate
import ru.sonnyritm.app.core.design.formatMinutes
import ru.sonnyritm.app.presentation.AppUiState
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun MorningScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onSaveWellbeing: (Int, String) -> Unit,
    onSavePlan: (String) -> Unit,
) {
    var mood by remember { mutableStateOf(0) }
    var moodNote by remember { mutableStateOf("") }
    var plan by remember(state.settings.morningPlan) { mutableStateOf(state.settings.morningPlan) }
    val greeting = when (LocalTime.now().hour) {
        in 5..11 -> "Доброе утро"
        in 12..17 -> "Добрый день"
        else -> "Добрый вечер"
    }
    val night = state.lastNight
    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(Modifier.statusBarsPadding().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Назад", tint = TextPrimary) }
                    Column {
                        Text(greeting, style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                        Text(formatDate(LocalDate.now()), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth(), color = Color(0xFF2A244C).copy(alpha = 0.92f)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.WbSunny, null, tint = Orange, modifier = Modifier.size(38.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Сегодня",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                        if (night?.estimatedSleepMinutes != null) {
                            Text(
                                formatMinutes(night.estimatedSleepMinutes),
                                style = MaterialTheme.typography.displayMedium,
                                color = TextPrimary,
                            )
                            Text("приблизительный ночной отдых", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        } else if (night != null && night.inBedMinutes > 0) {
                            Text(
                                formatMinutes(night.inBedMinutes),
                                style = MaterialTheme.typography.displayMedium,
                                color = TextPrimary,
                            )
                            Text("время в постели", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Продолжительность сна неизвестна: источник не передал стадии.",
                                style = MaterialTheme.typography.labelMedium,
                                color = Orange,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Ночь ещё не записана",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                            )
                            Text(
                                "Отметьте сон вручную или дождитесь автоматической оценки",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Засыпание", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                Text(formatClock(night?.bedTime), style = MaterialTheme.typography.titleMedium, color = Violet)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Подъём", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                Text(formatClock(night?.wakeTime), style = MaterialTheme.typography.titleMedium, color = Orange)
                            }
                        }
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("Как ты себя чувствуешь сегодня?", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text("Самочувствие используется только в вашей аналитике.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val labels = listOf("Плохо", "Так себе", "Нормально", "Хорошо", "Отлично")
                            val colors = listOf(Color(0xFFFCA5A5), Orange, Color(0xFFFDE68A), Color(0xFF86EFAC), Color(0xFF6EE7B7))
                            labels.forEachIndexed { index, label ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    IconButton(
                                        onClick = { mood = index + 1 },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(if (mood == index + 1) colors[index].copy(alpha = 0.30f) else Color.White.copy(alpha = 0.05f)),
                                    ) {
                                        Text(
                                            "${index + 1}",
                                            color = if (mood == index + 1) colors[index] else TextSecondary,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                    Text(label, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = moodNote,
                            onValueChange = { moodNote = it.take(200) },
                            label = { Text("Заметка о самочувствии") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                        )
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton(
                            "Сохранить самочувствие",
                            Modifier.fillMaxWidth(),
                            enabled = mood in 1..5,
                            onClick = { onSaveWellbeing(mood, moodNote) },
                        )
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("План на день", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = plan,
                            onValueChange = { plan = it.take(500) },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            placeholder = { Text("Что важно сделать сегодня?") },
                        )
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton("Сохранить план", Modifier.fillMaxWidth()) { onSavePlan(plan) }
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text("Утренние ориентиры", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        InfoLine("Среднее за 7 дней", formatMinutes(state.statsWeek.avgSleepMinutes))
                        Spacer(Modifier.height(7.dp))
                        InfoLine("Средний подъём", formatClock(state.nextAlarm))
                        Spacer(Modifier.height(7.dp))
                        Text(
                            "Будильник и утренний экран работают без интернета. Погода и расписание не влияют на срабатывание.",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
        }
    }
}
