package ru.sonnyritm.app.presentation.alarm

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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import ru.sonnyritm.app.R
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.EmptyState
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.Pill
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.SectionTitle
import ru.sonnyritm.app.core.design.Sky
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.design.formatClock
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import ru.sonnyritm.app.presentation.AppUiState
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

private val soundNames = listOf("dawn_light" to "Рассвет", "soft_rain" to "Тихий дождь", "morning_bells" to "Утренние колокола")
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
                        onClick = { editing = Alarm(hour = 7, minute = 0, windowMinutes = 10, gradual = true) },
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
                        editing = Alarm(hour = 7, minute = 0, windowMinutes = 10, gradual = true)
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
                        editing = Alarm(hour = 7, minute = 0, windowMinutes = 10, gradual = true)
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
    GlassCard(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(alarm.timeText, style = MaterialTheme.typography.displayMedium, color = if (alarm.enabled) TextPrimary else TextSecondary)
                        Spacer(Modifier.width(10.dp))
                        if (alarm.gradual && alarm.windowMinutes > 0) Pill("окно ${alarm.windowMinutes} мин", Sky)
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
                Text(soundNames.firstOrNull { it.first == alarm.soundKey }?.second ?: alarm.soundKey, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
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
    var volume by remember { mutableStateOf(initial.volume) }
    var gradual by remember { mutableStateOf(initial.gradual) }
    var window by remember { mutableStateOf(initial.windowMinutes) }
    var testMode by remember { mutableStateOf(false) }
    var repeat by remember { mutableStateOf(initial.repeatWeekly) }
    var snooze by remember { mutableStateOf(initial.snoozeMinutes) }
    var valid by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val deviceAlarmVolume by remember {
        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager
        val current = am?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 0
        val max = am?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 1
        mutableStateOf(if (max > 0) current.toFloat() / max else 0f)
    }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    val previewHandler = remember { Handler(Looper.getMainLooper()) }
    var previewRunnable by remember { mutableStateOf<Runnable?>(null) }

    fun stopPreview() {
        previewRunnable?.let { previewHandler.removeCallbacks(it) }
        previewRunnable = null
        val mp = previewPlayer
        previewPlayer = null
        mp?.let {
            runCatching { if (it.isPlaying) it.stop() }
            runCatching { it.release() }
            Log.d("AlarmScreen", "preview stopped")
        }
    }

    fun playPreview(key: String) {
        stopPreview()
        previewError = null
        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager
        val alarmVolume = am?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 0
        val alarmVolumeMax = am?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 0
        if (alarmVolumeMax <= 0 || alarmVolume <= 0) {
            previewError = "Системная громкость будильника выключена (0%). Приложение не меняет её само — увеличьте громкость будильника, чтобы услышать звук."
            return
        }
        val resId = when (key) {
            "soft_rain" -> R.raw.soft_rain
            "morning_bells" -> R.raw.morning_bells
            else -> R.raw.dawn_light
        }
        // Audio attributes must be set before the data source is prepared;
        // MediaPlayer.create() would prepare with the default media stream.
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            val afd = context.resources.openRawResourceFd(resId)
                ?: throw IllegalStateException("No file descriptor for raw resource $resId")
            afd.use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            mp.setOnErrorListener { _, what, extra ->
                Log.e("AlarmScreen", "preview error what=$what extra=$extra key=$key")
                previewError = "Не удалось воспроизвести звук. Попробуйте другой."
                true
            }
            mp.prepare()
        } catch (e: Exception) {
            Log.e("AlarmScreen", "preview preparation failed key=$key", e)
            runCatching { mp.release() }
            previewError = "Не удалось открыть звук «${soundNames.firstOrNull { it.first == key }?.second ?: key}». Файл повреждён или отсутствует."
            return
        }
        try {
            mp.isLooping = !testMode
            val start = 0.05f
            val target = volume
            mp.setVolume(if (testMode) start else 0.5f, if (testMode) start else 0.5f)
            mp.start()
            previewPlayer = mp
            if (testMode) {
                val totalMs = 12_000L
                val startAt = android.os.SystemClock.elapsedRealtime()
                val step = object : Runnable {
                    private var ticks = 0
                    override fun run() {
                        // The player may have been released while this tick was queued.
                        if (previewPlayer !== mp) return
                        val progress = ((android.os.SystemClock.elapsedRealtime() - startAt) / totalMs.toFloat()).coerceIn(0f, 1f)
                        val v = (start + (target - start) * progress).coerceIn(start, target)
                        runCatching { mp.setVolume(v, v) }
                        ticks++
                        if (ticks % 5 == 0) Log.d("AlarmScreen", "testRamp volume=${"%.2f".format(v)} progress=${"%.2f".format(progress)}")
                        if (progress < 1f) {
                            previewHandler.postDelayed(this, 200)
                        } else if (previewPlayer === mp) {
                            runCatching { mp.setVolume(target, target) }
                        }
                    }
                }
                previewRunnable = step
                previewHandler.post(step)
            }
            Log.d("AlarmScreen", "preview started key=$key isPlaying=${mp.isPlaying}")
        } catch (e: Exception) {
            stopPreview()
            runCatching { mp.release() }
            Log.e("AlarmScreen", "preview start failed key=$key", e)
            previewError = "Не удалось воспроизвести звук «${soundNames.firstOrNull { it.first == key }?.second ?: key}». Попробуйте другой звук."
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewHandler.removeCallbacksAndMessages(null)
            stopPreview()
        }
    }

    AlertDialog(
        onDismissRequest = {
            stopPreview()
            onDismiss()
        },
        title = { Text(if (initial.id == 0L) "Новый будильник" else "Настроить будильник") },
        text = {
            Column(
                Modifier
                    .height(520.dp)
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
                Text("Звук", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    soundNames.forEach { (key, title) ->
                        FilterChip(selected = sound == key, onClick = { stopPreview(); sound = key }, label = { Text(title, style = MaterialTheme.typography.labelMedium) })
                    }
                }
                if (previewError != null) {
                    Text(previewError!!, style = MaterialTheme.typography.bodySmall, color = Orange)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { playPreview(sound) }) { Text("Слушать") }
                    if (previewPlayer != null) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { stopPreview() }) { Text("Стоп") }
                    }
                }
                Text("Громкость ${(volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Slider(value = volume, onValueChange = { volume = it }, valueRange = 0.2f..1f)
                if (deviceAlarmVolume <= 0f) {
                    Text(
                        "Системная громкость будильника выключена (0%). Приложение не меняет её само: увеличьте громкость канала «Будильник», иначе сигнал будет беззвучным.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Orange,
                    )
                } else if (deviceAlarmVolume < 0.3f) {
                    Text(
                        "Системная громкость будильника низкая (${(deviceAlarmVolume * 100).toInt()}%). Поднимите её — приложение не меняет системную громкость само.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Orange,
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
                    if (gradual && window > 0) "Звук начнёт тихо и будет нарастать в течение выбранного окна" else "Пробуждение отключено",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Text("Длительность мягкого пробуждения", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 5, 10, 20, 30).forEach { w ->
                        FilterChip(selected = window == w, onClick = { window = w }, label = { Text(if (w == 0) "Выкл" else "$w мин", style = MaterialTheme.typography.labelMedium) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Тестовый режим", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = testMode,
                        onCheckedChange = {
                            testMode = it
                            if (it) stopPreview()
                        },
                    )
                }
                if (testMode) {
                    Text("Тест: громкость за 12 секунд вырастет с минимума до выбранной", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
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
                stopPreview()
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
                            gradual = gradual,
                            windowMinutes = window,
                            repeatWeekly = repeat,
                            snoozeMinutes = snooze,
                        )
                    )
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = { stopPreview(); onDismiss() }) { Text("Отмена") } },
    )
}
