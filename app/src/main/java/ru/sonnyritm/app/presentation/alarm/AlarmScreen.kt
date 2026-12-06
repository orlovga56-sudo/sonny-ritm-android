package ru.sonnyritm.app.presentation.alarm

import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ru.sonnyritm.app.core.alarm.AlarmService
import ru.sonnyritm.app.core.alarm.AlarmTestEvaluator
import ru.sonnyritm.app.core.alarm.AlarmTestPhase
import ru.sonnyritm.app.core.alarm.AlarmTestStateHolder
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.EmptyState
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.Pill
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.SecondaryButton
import ru.sonnyritm.app.core.design.SectionTitle
import ru.sonnyritm.app.core.design.Sky
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.design.formatClock
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.presentation.AppUiState
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

private val dayNames = mapOf(
    DayOfWeek.MONDAY to "Пн", DayOfWeek.TUESDAY to "Вт", DayOfWeek.WEDNESDAY to "Ср",
    DayOfWeek.THURSDAY to "Чт", DayOfWeek.FRIDAY to "Пт", DayOfWeek.SATURDAY to "Сб", DayOfWeek.SUNDAY to "Вс",
)

@Composable
fun AlarmScreen(
    state: AppUiState,
    onSave: (Alarm) -> Unit,
    onDelete: (Long) -> Unit,
    onToggle: (Alarm, Boolean) -> Unit,
) {
    var editing by remember { mutableStateOf<Alarm?>(null) }
    // A new alarm inherits the global default melody/volume/loudness, while
    // every existing alarm keeps its own persisted settings.
    fun newAlarm() = Alarm(
        hour = 7,
        minute = 0,
        windowMinutes = 10,
        gradual = true,
        soundKey = state.settings.alarmDefaultSoundKey,
        fallbackSoundKey = state.settings.alarmDefaultFallbackSoundKey,
        volume = state.settings.alarmDefaultVolume,
        louder = state.settings.alarmDefaultLouder,
    )
    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(
                    Modifier.statusBarsPadding().fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Будильник", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                        Text("Точное время и мягкое пробуждение", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    IconButton(
                        onClick = { editing = newAlarm() },
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Violet.copy(alpha = 0.16f)),
                    ) {
                        Icon(Icons.Rounded.Add, "Добавить", tint = Violet)
                    }
                }
            }
            if (!state.permissions.exactAlarms) {
                item {
                    GlassCard(Modifier.fillMaxWidth(), color = Color(0xFF3A2517).copy(alpha = 0.75f)) {
                        Text(
                            "Нет разрешения на точные будильники. Android может сдвинуть время. Разрешите его в профиле → разрешения.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Orange,
                        )
                    }
                }
            }
            if (state.alarms.isEmpty()) {
                item {
                    EmptyState(
                        "Будильников пока нет",
                        "Создайте первый будильник: время, дни недели, звук и постепенное пробуждение.",
                        Icons.Rounded.Alarm,
                    )
                }
                item {
                    PrimaryButton("Создать будильник", Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) {
                        editing = newAlarm()
                    }
                }
            } else {
                items(state.alarms.size) { index ->
                    val alarm = state.alarms[index]
                    AlarmCard(
                        alarm = alarm,
                        next = AlarmMath.nextTrigger(alarm, Instant.now()),
                        onToggle = { onToggle(alarm, it) },
                        onEdit = { editing = alarm },
                        onDelete = { onDelete(alarm.id) },
                    )
                }
                item {
                    PrimaryButton("Добавить будильник", Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) {
                        editing = newAlarm()
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
        }
    }
    editing?.let { alarm ->
        AlarmEditDialog(
            initial = alarm,
            onDismiss = { editing = null },
            onSave = {
                onSave(it)
                editing = null
            },
        )
    }
}

@Composable
private fun AlarmCard(
    alarm: Alarm,
    next: Instant?,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val soundTitle = remember(alarm.soundKey) { alarmSoundTitle(context, alarm.soundKey) }
    val soundWarning = remember(alarm.soundKey) { alarmSoundUnavailableMessage(context, alarm.soundKey) }
    GlassCard(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(alarm.timeText, style = MaterialTheme.typography.displayMedium, color = if (alarm.enabled) TextPrimary else TextSecondary)
                        Spacer(Modifier.width(10.dp))
                        if (alarm.gradual && alarm.windowMinutes > 0) Pill("окно ${alarm.windowMinutes} мин", Sky)
                        if (alarm.louder) {
                            Spacer(Modifier.width(4.dp))
                            Pill("громче", Orange)
                        }
                    }
                    Text(
                        alarm.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                Switch(checked = alarm.enabled, onCheckedChange = onToggle)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (alarm.repeatWeekly) alarm.days.sortedBy { it.value }.joinToString(", ") { dayNames[it] ?: "" }.ifBlank { "Каждый день" }
                else "Один раз",
                style = MaterialTheme.typography.labelMedium,
                color = Violet,
            )
            if (alarm.enabled && next != null) {
                Text("Следующее срабатывание: ${formatClock(next)}", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.MusicNote, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                Text(soundTitle, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Text("· ${(alarm.volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            if (soundWarning != null) {
                Text(soundWarning, style = MaterialTheme.typography.labelSmall, color = Orange)
            }
            Spacer(Modifier.height(8.dp))
            Row {
                TextButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Изменить")
                }
                TextButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(16.dp), tint = Orange)
                    Spacer(Modifier.width(4.dp))
                    Text("Удалить", color = Orange)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmEditDialog(initial: Alarm, onDismiss: () -> Unit, onSave: (Alarm) -> Unit) {
    var time by remember { mutableStateOf(initial.timeText) }
    var label by remember { mutableStateOf(initial.label) }
    var days by remember { mutableStateOf(initial.days) }
    var sound by remember { mutableStateOf(initial.soundKey) }
    var fallback by remember { mutableStateOf(initial.fallbackSoundKey) }
    var volume by remember { mutableStateOf(initial.volume.coerceIn(0.1f, 1f)) }
    var louder by remember { mutableStateOf(initial.louder) }
    var gradual by remember { mutableStateOf(initial.gradual) }
    var window by remember { mutableStateOf(initial.windowMinutes) }
    var testMode by remember { mutableStateOf(false) }
    // The self-check state lives in the service, not in this composable: an
    // Activity recreation or a late result can never be lost or duplicated.
    val testState by AlarmService.testState.collectAsStateWithLifecycle()
    var testStarting by remember { mutableStateOf(false) }
    var testStartError by remember { mutableStateOf<String?>(null) }
    // The service publishes COUNTDOWN within one main-loop pass. If nothing
    // arrives, the start was refused and the button must not stay disabled.
    LaunchedEffect(testStarting, testState.isRunning) {
        if (!testStarting) return@LaunchedEffect
        if (testState.isRunning) {
            testStarting = false
            return@LaunchedEffect
        }
        delay(3_000)
        // A result that arrived without a COUNTDOWN phase (for example "a real
        // alarm is ringing") is shown as the result; only total silence is an error.
        if (testStarting && !testState.isRunning && testState.result == null) {
            testStarting = false
            testStartError = "Не удалось запустить проверку: служба будильника не ответила."
        }
    }
    val testBusy = testStarting || testState.isRunning
    var repeat by remember { mutableStateOf(initial.repeatWeekly) }
    var snooze by remember { mutableStateOf(initial.snoozeMinutes) }
    var valid by remember { mutableStateOf(true) }
    var soundDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val soundTitle = remember(sound) { alarmSoundTitle(context, sound) }
    val soundSource = remember(sound) { alarmSoundSourceTitle(AlarmSoundRef.decode(sound).source) }
    val soundWarning = remember(sound) { alarmSoundUnavailableMessage(context, sound) }

    AlertDialog(
        onDismissRequest = {
            // A result the user has seen is cleared; a running check is not
            // interrupted and shows up again when the dialog is reopened.
            AlarmTestStateHolder.acknowledgeResult()
            onDismiss()
        },
        title = { Text(if (initial.id == 0L) "Новый будильник" else "Настроить будильник") },
        text = {
            Column(
                Modifier
                    .height(540.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text("Время ЧЧ:ММ") },
                    singleLine = true,
                    isError = !valid,
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(40) },
                    label = { Text("Название") },
                    singleLine = true,
                )
                Text("Дни недели", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    DayOfWeek.entries.forEach { day ->
                        FilterChip(
                            selected = day in days,
                            onClick = { days = if (day in days) days - day else days + day },
                            label = { Text(dayNames[day] ?: "", style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Повторять каждую неделю", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = repeat, onCheckedChange = { repeat = it })
                }

                SectionTitle("Звук будильника")
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Violet.copy(alpha = 0.10f))
                        .padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Violet, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(soundTitle, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Text(soundSource, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text(
                                "Громкость ${(volume * 100).toInt()}%" + if (louder) " · режим «Громче»" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                    }
                    if (soundWarning != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(soundWarning, style = MaterialTheme.typography.bodySmall, color = Orange)
                    }
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Мелодия и громкость", Modifier.fillMaxWidth(), icon = Icons.Rounded.MusicNote) {
                        soundDialog = true
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Проверить будильник", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text(
                            "Запускает короткий тест: выбранная и резервная мелодии, громкость, режим «Громче».",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                    SecondaryButton("Запустить проверку", Modifier.fillMaxWidth(), enabled = !testBusy) {
                        testStartError = null
                        val launched = runCatching {
                            context.startService(
                                Intent(context, AlarmService::class.java).apply {
                                    action = AlarmService.ACTION_TEST_ALARM
                                    putExtra("testSoundKey", sound)
                                    putExtra("testFallbackSoundKey", fallback)
                                    putExtra("testVolume", volume)
                                    putExtra("testLouder", louder)
                                    putExtra("testGradual", true)
                                    putExtra("testWindowMinutes", 10)
                                },
                            )
                        }.onFailure {
                            Log.w("AlarmScreen", "Self-check start refused", it)
                        }.getOrNull()
                        if (launched != null) {
                            testStarting = true
                        } else {
                            testStartError = "Не удалось запустить проверку: система отклонила запуск службы."
                        }
                    }
                }
                when (testState.phase) {
                    AlarmTestPhase.COUNTDOWN -> {
                        Text(
                            "Проверка запустится через ${(testState.countdownRemainingMs + 999) / 1000} с",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        TextButton(onClick = {
                            context.startService(
                                Intent(context, AlarmService::class.java).apply {
                                    action = AlarmService.ACTION_CANCEL_TEST
                                },
                            )
                        }) {
                            Text("Отменить проверку")
                        }
                    }
                    AlarmTestPhase.PLAYING -> {
                        Text(
                            "Идёт проверка звука… Она остановится сама через несколько секунд.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        TextButton(onClick = {
                            context.startService(
                                Intent(context, AlarmService::class.java).apply {
                                    action = AlarmService.ACTION_CANCEL_TEST
                                },
                            )
                        }) {
                            Text("Остановить проверку")
                        }
                    }
                    AlarmTestPhase.IDLE -> Unit
                }
                testStartError?.let { error ->
                    Text(error, style = MaterialTheme.typography.bodySmall, color = Orange)
                }
                testState.result?.let { result ->
                    val ok = result.error == null && result.started
                    Text(
                        AlarmTestEvaluator.describe(result),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) TextSecondary else Orange,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Мягкое пробуждение", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = gradual,
                        onCheckedChange = {
                            gradual = it
                            if (it && window <= 0) window = 10
                        },
                    )
                }
                Text(
                    if (gradual && window > 0) "Звук начнёт тихо и будет нарастать в течение выбранного окна до выбранной громкости" else "Пробуждение отключено",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Text("Длительность мягкого пробуждения", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 5, 10, 20, 30).forEach { w ->
                        FilterChip(selected = window == w, onClick = { window = w }, label = { Text(if (w == 0) "Выкл" else "$w мин", style = MaterialTheme.typography.labelMedium) })
                    }
                }
                Text("Отложить на ${snooze} мин", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Slider(value = snooze.toFloat(), onValueChange = { snooze = it.toInt() }, valueRange = 5f..30f, steps = 4)
                Text(
                    "Пробуждение настраивается вручную и не опирается на данные фаз сна без достоверной базы.",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = runCatching { LocalTime.parse(time.trim()) }.getOrNull()
                valid = parsed != null
                if (parsed != null) {
                    onSave(
                        initial.copy(
                            hour = parsed.hour,
                            minute = parsed.minute,
                            label = label.ifBlank { "Подъём" },
                            days = days,
                            soundKey = sound,
                            volume = volume,
                            louder = louder,
                            fallbackSoundKey = fallback,
                            gradual = gradual,
                            windowMinutes = window,
                            repeatWeekly = repeat,
                            snoozeMinutes = snooze,
                        )
                    )
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )

    if (soundDialog) {
        AlarmSoundDialog(
            initialSoundKey = sound,
            initialVolume = volume,
            initialLouder = louder,
            initialTestMode = testMode,
            initialFallbackSoundKey = fallback,
            onDismiss = { soundDialog = false },
            onConfirm = { key, fallbackKey, selectedVolume, selectedLouder ->
                sound = key
                fallback = fallbackKey
                volume = selectedVolume
                louder = selectedLouder
                soundDialog = false
            },
        )
    }
}
