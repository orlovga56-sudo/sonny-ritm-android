package ru.sonnyritm.app.presentation.sleep

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.EmptyState
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.InfoLine
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.Pill
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.ScreenHeader
import ru.sonnyritm.app.core.design.SecondaryButton
import ru.sonnyritm.app.core.design.SectionTitle
import ru.sonnyritm.app.core.design.Sky
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.CardNavy
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.design.formatClock
import ru.sonnyritm.app.core.design.formatDate
import ru.sonnyritm.app.core.design.formatMinutes
import ru.sonnyritm.app.domain.usecase.SleepEditCalculator
import ru.sonnyritm.app.domain.usecase.SleepEditResult
import ru.sonnyritm.app.domain.model.DaySleepPlan
import ru.sonnyritm.app.domain.model.SleepPlan
import ru.sonnyritm.app.domain.model.SleepPlanCalculator
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.presentation.AppUiState
import ru.sonnyritm.app.presentation.explanation
import ru.sonnyritm.app.presentation.hasStageBreakdown
import ru.sonnyritm.app.presentation.label
import java.time.Instant

@Composable
private fun SleepPlanCard(
    settings: UserSettings,
    nextAlarm: Instant?,
    onSave: (SleepPlan) -> Unit,
    onSaveDay: (Int, DaySleepPlan) -> Unit,
) {
    var desiredMinutes by remember(settings.sleepPlanDesiredMinutes) {
        mutableStateOf(settings.sleepPlanDesiredMinutes.coerceIn(240, 600))
    }
    var bedtimeOverride by remember(settings.sleepPlanBedtimeMinutes) { mutableStateOf(settings.sleepPlanBedtimeMinutes) }
    var bedtimeInput by remember(settings.sleepPlanBedtimeMinutes) {
        mutableStateOf(settings.sleepPlanBedtimeMinutes?.let { SleepPlanCalculator.formatClock(it * 60_000L) } ?: "")
    }
    var reminderEnabled by remember(settings.eveningReminderEnabled) { mutableStateOf(settings.eveningReminderEnabled) }
    var reminderMinutes by remember(settings.eveningReminderMinutesBeforeSleep) {
        mutableStateOf(settings.eveningReminderMinutesBeforeSleep)
    }

    val bedtime = nextAlarm?.let { SleepPlanCalculator.bedtime(it, desiredMinutes, bedtimeOverride) }

    SectionTitle("План сна")
    Spacer(Modifier.height(8.dp))
    Text(
        "Сколько вы спите по плану и когда лучше лечь. Это личная оценка режима и не медицинская рекомендация.",
        style = MaterialTheme.typography.bodyMedium,
        color = TextSecondary,
    )
    Spacer(Modifier.height(12.dp))
    Text("Желаемая продолжительность сна", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
    Spacer(Modifier.height(4.dp))
    Slider(
        value = desiredMinutes / 60f,
        onValueChange = { desiredMinutes = (it * 60f).toInt().coerceIn(240, 600) },
        valueRange = 4f..10f,
    )
    Text(
        "≈ ${desiredMinutes / 60} ч ${desiredMinutes % 60} мин",
        style = MaterialTheme.typography.bodyMedium,
        color = TextPrimary,
    )
    Spacer(Modifier.height(12.dp))
    Text("Ориентировочный режим", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
    if (bedtime != null) {
        Text(
            "Ориентировочно отход ко сну: ${SleepPlanCalculator.formatClock(bedtime.toEpochMilli())}",
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
        )
        Text(
            "До отхода ко сну осталось примерно ${SleepPlanCalculator.minutesToBedtime(bedtime, Instant.now())} мин. Подготовка ко сну — это мягкое пробуждение и спокойный звук.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    } else {
        Text(
            "Сначала создайте активный будильник — ориентировочное время отхода ко сну рассчитывается по следующему пробуждению.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = bedtimeInput,
        onValueChange = { text ->
            bedtimeInput = text
            bedtimeOverride = parseBedtime(text)
        },
        label = { Text("Собственное время отхода ко сну (ЧЧ:ММ, необязательно)") },
        singleLine = true,
    )
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Напоминание перед сном", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                "Напоминание «Пора готовиться ко сну» не должно мешать отдыху.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
    }
    if (reminderEnabled) {
        OutlinedTextField(
            value = reminderMinutes.toString(),
            onValueChange = { reminderMinutes = it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 },
            label = { Text("За сколько минут до сна напоминание") },
            singleLine = true,
        )
    }
    Spacer(Modifier.height(12.dp))
    PrimaryButton("Сохранить план", Modifier.fillMaxWidth()) {
        onSave(
            SleepPlan(
                desiredSleepMinutes = desiredMinutes,
                bedtimeMinutes = bedtimeOverride,
                eveningReminderEnabled = reminderEnabled,
                eveningReminderMinutesBeforeSleep = reminderMinutes,
            ),
        )
    }
    WeeklyPlanSection(settings = settings, onSaveDay = onSaveDay)
}

private fun weekdayName(isoDayOfWeek: Int): String = when (isoDayOfWeek) {
    1 -> "Понедельник"
    2 -> "Вторник"
    3 -> "Среда"
    4 -> "Четверг"
    5 -> "Пятница"
    6 -> "Суббота"
    7 -> "Воскресенье"
    else -> ""
}

private fun describePlan(plan: SleepPlan): String {
    val duration = "${plan.desiredSleepMinutes / 60} ч" +
        (plan.desiredSleepMinutes % 60).takeIf { it > 0 }?.let { " $it мин" }.orEmpty()
    val bedtime = plan.bedtimeMinutes?.let { " · отбой ${SleepPlanCalculator.formatClock(it * 60_000L)}" }.orEmpty()
    val reminder = if (plan.eveningReminderEnabled) " · напоминание" else ""
    return duration + bedtime + reminder
}

/**
 * Per-weekday overrides of the shared plan. A day without its own plan simply
 * inherits the shared values, so users who never open this section keep the
 * v1.4.4/v1.4.5 behaviour.
 */
@Composable
private fun WeeklyPlanSection(
    settings: UserSettings,
    onSaveDay: (Int, DaySleepPlan) -> Unit,
) {
    var expandedDay by remember { mutableStateOf<Int?>(null) }
    Spacer(Modifier.height(16.dp))
    Text("По дням недели", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
    Spacer(Modifier.height(4.dp))
    Text(
        "Общий план действует для каждого вечера. При необходимости задайте отдельный план для конкретного дня — например, более поздний отбой в пятницу.",
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary,
    )
    Spacer(Modifier.height(4.dp))
    (1..7).forEach { day ->
        val override = settings.weeklySleepPlan.forDay(day)
        val effective = override.resolve(settings.sharedSleepPlan)
        val expanded = expandedDay == day
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expandedDay = if (expanded) null else day }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(weekdayName(day), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text(
                    (if (override.isEmpty) "как общий план · " else "свой план · ") + describePlan(effective),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (override.isEmpty) TextSecondary else Sky,
                )
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = TextSecondary,
            )
        }
        if (expanded) {
            DayPlanEditor(
                shared = settings.sharedSleepPlan,
                override = override,
                onSave = { onSaveDay(day, it) },
                onClear = { onSaveDay(day, DaySleepPlan()) },
            )
        }
    }
}

@Composable
private fun DayPlanEditor(
    shared: SleepPlan,
    override: DaySleepPlan,
    onSave: (DaySleepPlan) -> Unit,
    onClear: () -> Unit,
) {
    var ownPlan by remember(override) { mutableStateOf(!override.isEmpty) }
    var desiredMinutes by remember(override) {
        mutableStateOf((override.desiredSleepMinutes ?: shared.desiredSleepMinutes).coerceIn(240, 600))
    }
    var bedtimeOverride by remember(override) { mutableStateOf(override.bedtimeMinutes) }
    var bedtimeInput by remember(override) {
        mutableStateOf(override.bedtimeMinutes?.let { SleepPlanCalculator.formatClock(it * 60_000L) } ?: "")
    }
    var reminderEnabled by remember(override) {
        mutableStateOf(override.eveningReminderEnabled ?: shared.eveningReminderEnabled)
    }
    var reminderMinutes by remember(override) {
        mutableStateOf(override.eveningReminderMinutesBeforeSleep ?: shared.eveningReminderMinutesBeforeSleep)
    }

    Column(Modifier.padding(start = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Свой план для этого дня", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(checked = ownPlan, onCheckedChange = { ownPlan = it })
        }
        if (!ownPlan) {
            Text(
                "День использует общий план. Выключение переключателя и сохранение вернёт общие значения.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            if (!override.isEmpty) {
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Вернуть общий план", Modifier.fillMaxWidth(), onClick = onClear)
            }
            return@Column
        }
        Spacer(Modifier.height(8.dp))
        Text("Желаемая продолжительность сна", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Slider(
            value = desiredMinutes / 60f,
            onValueChange = { desiredMinutes = (it * 60f).toInt().coerceIn(240, 600) },
            valueRange = 4f..10f,
        )
        Text(
            "≈ ${desiredMinutes / 60} ч ${desiredMinutes % 60} мин",
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = bedtimeInput,
            onValueChange = { text ->
                bedtimeInput = text
                bedtimeOverride = parseBedtime(text)
            },
            label = { Text("Собственное время отбоя (ЧЧ:ММ, пусто — как в общем плане)") },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Напоминание перед сном", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
        }
        if (reminderEnabled) {
            OutlinedTextField(
                value = reminderMinutes.toString(),
                onValueChange = { reminderMinutes = it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 },
                label = { Text("За сколько минут до сна напоминание") },
                singleLine = true,
            )
        }
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Сохранить день", Modifier.fillMaxWidth()) {
            // Fields equal to the shared plan are stored as "inherit" so the
            // day really follows the shared value if it changes later.
            onSave(
                DaySleepPlan(
                    desiredSleepMinutes = desiredMinutes.takeIf { it != shared.desiredSleepMinutes },
                    bedtimeMinutes = bedtimeOverride?.takeIf { it != shared.bedtimeMinutes },
                    eveningReminderEnabled = reminderEnabled.takeIf { it != shared.eveningReminderEnabled },
                    eveningReminderMinutesBeforeSleep = reminderMinutes.takeIf { it != shared.eveningReminderMinutesBeforeSleep },
                ),
            )
        }
    }
}

private fun parseBedtime(raw: String): Int? {
    val normalized = raw.trim()
    if (normalized.isBlank()) return null
    val parts = normalized.split(":")
    val hours = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val minutes = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return (hours * 60 + minutes).coerceIn(0, 1439)
}

@Composable
fun SleepScreen(
    state: AppUiState,
    onRefreshPermissions: () -> Unit,
    onStartManual: () -> Unit,
    onFinishManual: () -> Unit,
    onDetect: () -> Unit,
    onEditNight: (Long, String, String) -> Unit,
    onHistory: () -> Unit,
    onPermissions: () -> Unit,
    onSaveSleepPlan: (SleepPlan) -> Unit,
    onSaveDaySleepPlan: (Int, DaySleepPlan) -> Unit,
) {
    var editNight by remember { mutableStateOf(false) }
    val night = state.lastNight
    val manualStarted = state.settings.manualSleepStartedAt?.let(Instant::ofEpochMilli)
    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(Modifier.statusBarsPadding()) {
                    ScreenHeader("Сон", "Как прошла ночь", trailing = {
                        IconButton(onClick = onHistory) {
                            Icon(Icons.Rounded.History, "История", tint = TextSecondary)
                        }
                    })
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.LockOpen, null, tint = if (state.permissions.usageAccess) Sky else Orange)
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (state.permissions.usageAccess) "Доступ к статистике включён" else "Нужен доступ к статистике",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    "События включения и выключения экрана помогают оценить ночной отдых. Другие приложения не анализируются.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        if (!state.permissions.usageAccess) {
                            PrimaryButton("Разрешить доступ", Modifier.fillMaxWidth(), onClick = onPermissions)
                        } else {
                            SecondaryButton("Проверить разрешение", Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh) {
                                onRefreshPermissions()
                            }
                        }
                    }
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        SectionTitle("Автоматическая оценка")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Приложение разделяет ночь на отдельные интервалы неактивности экрана. Ночные включения телефона не склеиваются в один непрерывный сон.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        PrimaryButton(
                            if (state.busy) "Анализируем…" else "Проверить прошедшую ночь",
                            Modifier.fillMaxWidth(),
                            icon = Icons.Rounded.Refresh,
                            enabled = state.permissions.usageAccess && !state.busy,
                            onClick = onDetect,
                        )
                        if (!state.settings.useAutomaticTracking) {
                            Spacer(Modifier.height(8.dp))
                            Text("Автоматический режим отключён в профиле.", style = MaterialTheme.typography.labelMedium, color = Orange)
                        }
                    }
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth(), color = CardNavy) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("Ручной режим")
                            Pill("резервный", Orange)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Если доступ к статистике недоступен, отметьте начало отдыха и пробуждение вручную. Эти данные честно помечаются как ручные.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        if (manualStarted != null) {
                            Text("Начало: ${formatClock(manualStarted)}", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Spacer(Modifier.height(10.dp))
                            PrimaryButton("Я проснулся", Modifier.fillMaxWidth(), icon = Icons.Rounded.Stop, onClick = onFinishManual)
                        } else {
                            SecondaryButton("Отметить начало сна", Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow) {
                                onStartManual()
                            }
                        }
                    }
                }
            }

            item {
                SleepPlanCard(
                    settings = state.settings,
                    nextAlarm = state.nextAlarm,
                    onSave = onSaveSleepPlan,
                    onSaveDay = onSaveDaySleepPlan,
                )
            }

            item {
                if (night == null) {
                    EmptyState(
                        "Ночь ещё не записана",
                        "Предоставьте доступ к статистике или отметьте сон вручную. После пробуждения здесь появится история интервалов.",
                        Icons.Rounded.Bedtime,
                    )
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text("Последняя ночь", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                    Text(formatDate(night.date), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                }
                                IconButton(onClick = { editNight = true }) {
                                    Icon(Icons.Rounded.Edit, "Исправить время", tint = TextSecondary)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            if (night.estimatedSleepMinutes != null) {
                                Text(
                                    formatMinutes(night.estimatedSleepMinutes),
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = TextPrimary,
                                )
                                Text(
                                    night.dataQuality.label(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                )
                            } else {
                                Text(
                                    formatMinutes(night.inBedMinutes),
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = TextPrimary,
                                )
                                Text("время в постели", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Продолжительность сна неизвестна: ${night.dataQuality.explanation()}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Orange,
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            InfoLine(
                                "Последняя активность перед сном",
                                formatClock(night.lastActivity),
                            )
                            Spacer(Modifier.height(7.dp))
                            InfoLine("В постели", formatMinutes(night.inBedMinutes))
                            Spacer(Modifier.height(7.dp))
                            InfoLine("Пробуждение", formatClock(night.wakeTime))
                            if (night.estimatedSleepMinutes != null) {
                                Spacer(Modifier.height(7.dp))
                                InfoLine("Ночные пробуждения", night.awakenings.toString())
                            }
                            if (night.hasStageBreakdown()) {
                                if (night.deepSleepMinutes != null) {
                                    Spacer(Modifier.height(7.dp))
                                    InfoLine("Глубокий сон", formatMinutes(night.deepSleepMinutes))
                                }
                                if (night.remSleepMinutes != null) {
                                    Spacer(Modifier.height(7.dp))
                                    InfoLine("REM-сон", formatMinutes(night.remSleepMinutes))
                                }
                                if (night.lightSleepMinutes != null) {
                                    Spacer(Modifier.height(7.dp))
                                    InfoLine("Лёгкий сон", formatMinutes(night.lightSleepMinutes))
                                }
                            }
                            if (night.source.name == "AUTO") {
                                Spacer(Modifier.height(7.dp))
                                InfoLine("Неактивность экрана", formatMinutes(night.inactivityMinutes))
                            }
                            Spacer(Modifier.height(7.dp))
                            InfoLine(
                                "Источник",
                                night.source.label() + if (night.manuallyEdited) " · исправлено вручную" else "",
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                night.dataQuality.explanation(),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                            if (night.intervals.isNotEmpty()) {
                                Spacer(Modifier.height(14.dp))
                                Text("Интервалы", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Spacer(Modifier.height(6.dp))
                                night.intervals.forEach { interval ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text("${formatClock(interval.start)} — ${formatClock(interval.end)}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                        Text(formatMinutes(interval.minutes), style = MaterialTheme.typography.labelMedium, color = Sky)
                                    }
                                }
                            }
                            if (night.note.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(night.note, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp).navigationBarsPadding()) }
        }
    }
    if (editNight && night != null) {
        var bed by remember(night.id) { mutableStateOf(formatClock(night.bedTime)) }
        var wake by remember(night.id) { mutableStateOf(formatClock(night.wakeTime)) }
        var error by remember(night.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editNight = false },
            title = { Text("Исправить время сна") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Введите время в формате ЧЧ:ММ. Продолжительность, интервалы и статистика будут пересчитаны.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(value = bed, onValueChange = { bed = it; error = null }, label = { Text("Засыпание") }, singleLine = true)
                    OutlinedTextField(value = wake, onValueChange = { wake = it; error = null }, label = { Text("Пробуждение") }, singleLine = true)
                    if (error != null) {
                        Text(error!!, style = MaterialTheme.typography.bodyMedium, color = Orange)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (val result = SleepEditCalculator.edit(night, bed, wake)) {
                        is SleepEditResult.Success -> {
                            onEditNight(night.id, bed, wake)
                            editNight = false
                        }
                        is SleepEditResult.Error -> error = result.message
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { editNight = false }) { Text("Отмена") } },
        )
    }
}
