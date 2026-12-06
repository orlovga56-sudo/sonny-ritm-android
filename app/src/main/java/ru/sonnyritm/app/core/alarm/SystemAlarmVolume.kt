package ru.sonnyritm.app.core.alarm

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings

/**
 * Honest description of the Android alarm stream. The app never changes the
 * system volume on its own; it only explains why the ringtone could be silent
 * and offers a shortcut to the system settings.
 */
data class SystemAlarmVolume(
    val current: Int,
    val max: Int,
) {
    val fraction: Float
        get() = if (max <= 0) 0f else (current.toFloat() / max).coerceIn(0f, 1f)

    val isMuted: Boolean
        get() = max <= 0 || current <= 0

    val isLow: Boolean
        get() = !isMuted && fraction < LOW_THRESHOLD

    val warning: String?
        get() = when {
            isMuted -> "Системная громкость будильника выключена (0%). Приложение не меняет её само — включите канал «Будильник», иначе сигнал будет беззвучным."
            isLow -> "Системная громкость будильника низкая (${(fraction * 100).toInt()}%). Поднимите её в настройках звука — приложение не меняет системную громкость без вашего согласия."
            else -> null
        }

    companion object {
        const val LOW_THRESHOLD = 0.3f
    }
}

object SystemAlarmVolumeReader {
    fun read(context: Context): SystemAlarmVolume {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return SystemAlarmVolume(0, 0)
        return runCatching {
            SystemAlarmVolume(
                current = manager.getStreamVolume(AudioManager.STREAM_ALARM),
                max = manager.getStreamMaxVolume(AudioManager.STREAM_ALARM),
            )
        }.getOrDefault(SystemAlarmVolume(0, 0))
    }

    /** Opens the system sound screen; there is no public API to change it directly. */
    fun soundSettingsIntent(): Intent =
        Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
