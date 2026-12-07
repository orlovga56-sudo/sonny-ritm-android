package ru.sonnyritm.app.presentation.alarm

import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.alarm.AlarmPreviewController
import ru.sonnyritm.app.core.alarm.AlarmPreviewPlayer
import ru.sonnyritm.app.core.alarm.PreviewResult
import ru.sonnyritm.app.core.alarm.PreviewVolumePolicy
import ru.sonnyritm.app.core.alarm.SystemAlarmVolumeReader
import ru.sonnyritm.app.core.alarm.SystemSoundCatalog
import ru.sonnyritm.app.core.alarm.SystemSoundOption
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.SecondaryButton
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.AlarmSoundSource
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

private enum class SoundTab(val label: String) {
    APP("Мелодии приложения"),
    SYSTEM("Системные"),
    USER("Моя музыка"),
}

/**
 * Full melody section: three sources, per-sound preview, volume, optional
 * loudness enhancement and an honest system-volume warning.
 *
 * The same dialog is used for one alarm and for the global default of new
 * alarms, so both settings behave identically.
 */
@Composable
fun AlarmSoundDialog(
    initialSoundKey: String,
    initialVolume: Float,
    initialLouder: Boolean,
    title: String = "Звук будильника",
    initialTestMode: Boolean = false,
    initialFallbackSoundKey: String = BuiltInAlarmSounds.DEFAULT_KEY,
    /** Injectable for UI tests; production always uses the real player. */
    previewFactory: (android.content.Context) -> AlarmPreviewController = { AlarmPreviewPlayer(it) },
    onDismiss: () -> Unit,
    onConfirm: (soundKey: String, fallbackSoundKey: String, volume: Float, louder: Boolean) -> Unit,
) {
    val context = LocalContext.current
    var soundKey by remember { mutableStateOf(initialSoundKey) }
    var fallbackSoundKey by remember { mutableStateOf(initialFallbackSoundKey) }
    var volume by remember { mutableStateOf(initialVolume.coerceIn(0f, 1f)) }
    var louder by remember { mutableStateOf(initialLouder) }
    var tab by remember { mutableStateOf(SoundTab.APP) }
    var status by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<String?>(null) }
    var testMode by remember { mutableStateOf(initialTestMode) }
    var systemVolume by remember { mutableStateOf(SystemAlarmVolumeReader.read(context)) }

    val preview = remember { previewFactory(context) }
    val systemSounds = remember { SystemSoundCatalog.alarmSounds(context) }
    val currentRef = AlarmSoundRef.decode(soundKey)
    val currentTitle = alarmSoundTitle(context, soundKey)
    val unavailable = alarmSoundUnavailableMessage(context, soundKey)

    fun stopPreview() {
        preview.stop()
        playing = null
    }

    fun select(ref: AlarmSoundRef) {
        stopPreview()
        soundKey = ref.storageValue
        status = alarmSoundUnavailableMessage(context, ref.storageValue)
    }

    fun previewSound(ref: AlarmSoundRef) {
        systemVolume = SystemAlarmVolumeReader.read(context)
        // Preview loudness is the phone's media volume. The alarm volume
        // slider (and the "louder" switch) must never attenuate or boost it:
        // normal preview means relative MediaPlayer gain 1.0f, test mode ramps
        // from 0.05f to 1.0f. In both cases the actual loudness is STREAM_MUSIC.
        val startLevel = PreviewVolumePolicy.startLevel(testMode)
        val rampMs = if (testMode) PreviewVolumePolicy.TEST_RAMP_MS else 0L
        val autoStopMs = if (testMode) PreviewVolumePolicy.TEST_RAMP_MS + 250L else 20_000L
        // toggle() is essential here: pressing Stop on an already playing
        // melody must only stop it. Calling play() unconditionally restarts
        // the sound and re-requests audio focus, which was the reported bug.
        status = when (
            val result = preview.toggle(
                ref = ref,
                onStopped = { playing = null },
                startFrom = startLevel,
                rampMs = rampMs,
                autoStopMs = autoStopMs,
            )
        ) {
            PreviewResult.Started -> null
            PreviewResult.Stopped -> null
            is PreviewResult.StartedWithFallback -> result.message
            is PreviewResult.Failed -> result.message
        }
        playing = preview.playingKey
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val granted = rememberUserSound(context, uri)
            select(AlarmSoundRef.user(uri.toString()))
            tab = SoundTab.USER
            status = if (granted) {
                "Музыка выбрана и доступ сохранён. Файл должен оставаться на устройстве."
            } else {
                "Музыка выбрана, но постоянный доступ не удалось сохранить. Файл может стать недоступным после перезагрузки — выберите запасную мелодию."
            }
        }
    }
    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        @Suppress("DEPRECATION")
        val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (uri != null) {
            select(AlarmSoundRef.system(uri.toString()))
            tab = SoundTab.SYSTEM
        }
    }

    DisposableEffect(Unit) {
        onDispose { preview.release() }
    }

    AlertDialog(
        onDismissRequest = {
            stopPreview()
            onDismiss()
        },
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .height(540.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassSoundHeader(
                    title = currentTitle,
                    source = alarmSoundSourceTitle(currentRef.source),
                    playing = playing == soundKey,
                    onPreview = { previewSound(currentRef) },
                )
                if (unavailable != null) {
                    Text(unavailable, style = MaterialTheme.typography.bodySmall, color = Orange)
                }
                if (status != null) {
                    Text(status!!, style = MaterialTheme.typography.bodySmall, color = Orange)
                }
                Text(
                    "Предпрослушивание использует обычную громкость мультимедиа телефона. Настройки громкости будильника применяются только при его срабатывании.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SoundTab.entries.forEach { item ->
                        FilterChip(
                            selected = tab == item,
                            onClick = {
                                stopPreview()
                                tab = item
                            },
                            label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                when (tab) {
                    SoundTab.APP -> {
                        BuiltInAlarmSounds.all.forEach { sound ->
                            SoundRow(
                                title = sound.title,
                                subtitle = "${BuiltInAlarmSounds.characterTitle(sound.character)} · ${sound.description}",
                                selected = currentRef.source == AlarmSoundSource.APP && currentRef.identifier == sound.key,
                                playing = playing == AlarmSoundRef.app(sound.key).storageValue,
                                onSelect = { select(AlarmSoundRef.app(sound.key)) },
                                onPreview = { previewSound(AlarmSoundRef.app(sound.key)) },
                            )
                        }
                    }
                    SoundTab.SYSTEM -> {
                        if (systemSounds.isEmpty()) {
                            Text(
                                "Не удалось прочитать список системных мелодий. Откройте штатный выбор Android.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        systemSounds.forEach { sound ->
                            val ref = AlarmSoundRef.system(sound.uri)
                            SoundRow(
                                title = sound.title,
                                subtitle = "Системный звук",
                                selected = currentRef.source == AlarmSoundSource.SYSTEM && currentRef.identifier == sound.uri,
                                playing = playing == ref.storageValue,
                                onSelect = { select(ref) },
                                onPreview = { previewSound(ref) },
                            )
                        }
                        SecondaryButton("Открыть системный выбор мелодии", Modifier.fillMaxWidth()) {
                            runCatching { systemPicker.launch(SystemSoundCatalog.pickerIntent()) }
                                .onFailure {
                                    Log.w("AlarmSoundDialog", "System ringtone picker is unavailable", it)
                                    status = "На этом устройстве нет системного окна выбора мелодии. Выберите из списка выше."
                                }
                        }
                    }
                    SoundTab.USER -> {
                        Text(
                            "Выберите аудиофайл на телефоне. Приложение не запрашивает доступ ко всем файлам — используется системный выбор документа.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        SecondaryButton("Выбрать музыку", Modifier.fillMaxWidth(), icon = Icons.Rounded.MusicNote) {
                            audioPicker.launch(arrayOf("audio/*"))
                        }
                        if (currentRef.source == AlarmSoundSource.USER) {
                            SoundRow(
                                title = currentTitle,
                                subtitle = "Музыка с телефона",
                                selected = true,
                                playing = playing == soundKey,
                                onSelect = { },
                                onPreview = { previewSound(currentRef) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    "Громкость будильника: ${(volume * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
                Slider(
                    value = volume,
                    onValueChange = { volume = it },
                    valueRange = 0.1f..1f,
                    modifier = Modifier.semantics { contentDescription = "Громкость будильника" },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Громче", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text(
                            "Безопасное усиление примерно на 6 дБ через системный эквалайзер. Системная громкость не меняется; на неподдерживаемых устройствах режим просто не применяется.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                    Switch(
                        checked = louder,
                        onCheckedChange = { louder = it },
                        modifier = Modifier.semantics { contentDescription = "Громче" },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Тестовый режим", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = testMode,
                        onCheckedChange = { testMode = it },
                        modifier = Modifier.semantics { contentDescription = "Тестовый режим" },
                    )
                }
                if (testMode) {
                    Text(
                        "Тест: громкость предпрослушивания за 12 секунд вырастет с минимума до полной громкости мультимедиа",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }

                Text("Резервная мелодия", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Text(
                    "Проигрывается, если выбранная основная мелодия недоступна (файл удалён, доступ потерян).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BuiltInAlarmSounds.all.forEach { sound ->
                        SoundRow(
                            title = sound.title,
                            subtitle = "${BuiltInAlarmSounds.characterTitle(sound.character)} · ${sound.description}",
                            selected = fallbackSoundKey == sound.key,
                            playing = playing == AlarmSoundRef.app(sound.key).storageValue,
                            onSelect = { fallbackSoundKey = sound.key },
                            onPreview = { previewSound(AlarmSoundRef.app(sound.key)) },
                        )
                    }
                }

                val warning = systemVolume.warning
                if (warning != null) {
                    Text(warning, style = MaterialTheme.typography.bodySmall, color = Orange)
                }
                TextButton(onClick = {
                    systemVolume = SystemAlarmVolumeReader.read(context)
                    runCatching { context.startActivity(SystemAlarmVolumeReader.soundSettingsIntent()) }
                }) {
                    Text("Открыть настройки звука Android")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                stopPreview()
                onConfirm(soundKey, fallbackSoundKey, volume, louder)
            }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = {
                stopPreview()
                onDismiss()
            }) { Text("Отмена") }
        },
    )
}

@Composable
private fun GlassSoundHeader(
    title: String,
    source: String,
    playing: Boolean,
    onPreview: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Violet.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Текущая мелодия", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.Medium)
            Text(source, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        IconButton(onClick = onPreview) {
            Icon(
                if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Остановить прослушивание" else "Прослушать",
                tint = Violet,
            )
        }
    }
}

@Composable
private fun SoundRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    playing: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Violet.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onSelect, modifier = Modifier.weight(1f)) {
            if (selected) {
                Icon(Icons.Rounded.Check, null, tint = Violet, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Column(Modifier.fillMaxWidth()) {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
        IconButton(onClick = onPreview) {
            Icon(
                if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Остановить" else "Прослушать $title",
                tint = Violet,
            )
        }
    }
}

/**
 * SAF grants are tied to the URI. Requesting a persistable grant is not
 * supported by every provider, so a failure is logged and the temporary grant
 * still works for the current session; the UI explains the limitation.
 */
private fun rememberUserSound(context: android.content.Context, uri: Uri): Boolean {
    return runCatching {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
    }.isSuccess
}
