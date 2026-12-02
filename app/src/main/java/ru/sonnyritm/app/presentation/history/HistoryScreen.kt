package ru.sonnyritm.app.presentation.history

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.EmptyState
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.Pill
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.design.formatClock
import ru.sonnyritm.app.core.design.formatDate
import ru.sonnyritm.app.core.design.formatMinutes
import ru.sonnyritm.app.presentation.AppUiState

@Composable
fun HistoryScreen(state: AppUiState, onBack: () -> Unit, onDelete: (Long) -> Unit) {
    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.statusBarsPadding().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Назад", tint = TextPrimary) }
                    Column {
                        Text("История сна", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                        Text("${state.nights.size} записей", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    }
                }
            }
            if (state.nights.isEmpty()) {
                item {
                    EmptyState(
                        "История пуста",
                        "Записи появятся после автоматической оценки или ручной отметки сна.",
                        Icons.Rounded.History,
                    )
                }
            } else {
                items(state.nights, key = { it.id }) { night ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                Column(Modifier.weight(1f)) {
                                    Text(formatDate(night.date), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text(
                                        "${formatClock(night.bedTime)} — ${formatClock(night.wakeTime)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(formatMinutes(night.estimatedSleepMinutes), style = MaterialTheme.typography.titleMedium, color = Violet)
                                    Pill(
                                        when (night.source.name) {
                                            "AUTO" -> "авто"
                                            "HEALTH_CONNECT" -> "Health"
                                            else -> "вручную"
                                        },
                                        TextSecondary,
                                    )
                                }
                            }
                            Spacer(Modifier.height(7.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "Интервалов: ${night.intervals.size} · пробуждений: ${night.awakenings}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                )
                                IconButton(onClick = { onDelete(night.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, "Удалить", tint = Orange, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (night.note.isNotBlank()) {
                                Text(night.note, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
        }
    }
}
