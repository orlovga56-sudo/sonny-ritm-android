package ru.sonnyritm.app.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.alarm.SystemAlarmVolumeReader
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.SecondaryButton
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.domain.model.AlarmSoundSource
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.presentation.alarm.AlarmSoundDialog
import ru.sonnyritm.app.presentation.alarm.alarmSoundSourceTitle
import ru.sonnyritm.app.presentation.alarm.alarmSoundTitle
import ru.sonnyritm.app.presentation.alarm.alarmSoundUnavailableMessage

/**
 * Global melody defaults for newly created alarms. Existing alarms keep their
 * own melody, so changing this card never silently rewrites a saved schedule.
 */
@Composable
fun AlarmSoundDefaultsCard(
    soundKey: String,
    volume: Float,
    louder: Boolean,
    fallbackSoundKey: String = BuiltInAlarmSounds.DEFAULT_KEY,
    onSave: (soundKey: String, fallbackSoundKey: String, volume: Float, louder: Boolean) -> Unit,
) {
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    val title = remember(soundKey) { alarmSoundTitle(context, soundKey) }
    val source = remember(soundKey) { alarmSoundSourceTitle(AlarmSoundRef.decode(soundKey).source) }
    val unavailable = remember(soundKey) { alarmSoundUnavailableMessage(context, soundKey) }
    val systemVolume = remember { SystemAlarmVolumeReader.read(context) }

    GlassCard(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.MusicNote, null, tint = Violet, modifier = Modifier.size(23.dp))
                Spacer(Modifier.width(10.dp))
                Text("Звук будильника", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Мелодия по умолчанию для новых будильников: $title.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Text(source, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Text(
                "Громкость ${(volume * 100).toInt()}%" + if (louder) " · режим «Громче» (+6 дБ)" else "",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            if (unavailable != null) {
                Spacer(Modifier.height(6.dp))
                Text(unavailable, style = MaterialTheme.typography.bodySmall, color = Orange)
            }
            systemVolume.warning?.let { warning ->
                Spacer(Modifier.height(6.dp))
                Text(warning, style = MaterialTheme.typography.bodySmall, color = Orange)
            }
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Настроить мелодию по умолчанию", Modifier.fillMaxWidth(), icon = Icons.Rounded.MusicNote) {
                showDialog = true
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Изменение затрагивает только новые будильники. Уже созданные сохраняют свою мелодию и громкость.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
    }

    if (showDialog) {
        AlarmSoundDialog(
            initialSoundKey = soundKey,
            initialVolume = volume,
            initialLouder = louder,
            initialFallbackSoundKey = fallbackSoundKey,
            title = "Мелодия по умолчанию",
            onDismiss = { showDialog = false },
            onConfirm = { key, fallbackKey, selectedVolume, selectedLouder ->
                showDialog = false
                onSave(key, fallbackKey, selectedVolume, selectedLouder)
            },
        )
    }
}
