package ru.sonnyritm.app.presentation.alarm

import android.content.Context
import ru.sonnyritm.app.core.alarm.AlarmAudioFactory
import ru.sonnyritm.app.core.alarm.SystemSoundCatalog
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.AlarmSoundSource
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

fun alarmSoundTitle(context: Context, stored: String): String {
    val ref = AlarmSoundRef.decode(stored)
    return when (ref.source) {
        AlarmSoundSource.APP ->
            BuiltInAlarmSounds.find(ref.identifier)?.title ?: "Встроенная мелодия"
        AlarmSoundSource.SYSTEM ->
            SystemSoundCatalog.title(context, ref.identifier) ?: "Системная мелодия"
        AlarmSoundSource.USER ->
            SystemSoundCatalog.userFileName(context, ref.identifier) ?: "Музыка с телефона"
    }
}

fun alarmSoundSourceTitle(source: AlarmSoundSource): String = when (source) {
    AlarmSoundSource.APP -> "Мелодия приложения · работает без интернета"
    AlarmSoundSource.SYSTEM -> "Системный звук Android"
    AlarmSoundSource.USER -> "Музыка с телефона"
}

/**
 * Returns a user-facing warning when a saved melody can no longer be opened.
 * Bundled melodies are always available, so they never produce a warning.
 */
fun alarmSoundUnavailableMessage(context: Context, stored: String): String? {
    val ref = AlarmSoundRef.decode(stored)
    if (ref.source == AlarmSoundSource.APP && BuiltInAlarmSounds.find(ref.identifier) != null) return null
    if (AlarmAudioFactory.isAvailable(context, ref)) return null
    return "Мелодия «${alarmSoundTitle(context, stored)}» недоступна: файл удалён, перемещён или доступ к нему потерян. Выберите другую мелодию — иначе будильник сыграет встроенный «Рассвет»."
}
