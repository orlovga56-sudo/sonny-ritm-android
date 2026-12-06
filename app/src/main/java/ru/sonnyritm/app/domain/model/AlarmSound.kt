package ru.sonnyritm.app.domain.model

/**
 * Where an alarm melody comes from.
 *
 * - [APP] is a bundled melody that works offline and always exists.
 * - [SYSTEM] is a ringtone/notification sound provided by Android. Its
 *   identifier is a content URI owned by the system.
 * - [USER] is a local audio file chosen through the Storage Access Framework.
 *   Its identifier is a content URI that the app keeps a read grant for.
 */
enum class AlarmSoundSource { APP, SYSTEM, USER }

/**
 * Persisted reference to one melody.
 *
 * The storage format is intentionally a single string (the existing
 * `AlarmEntity.soundKey` column) so old backups and databases stay valid:
 *
 * - `dawn_light` (legacy, no prefix) -> bundled melody [AlarmSoundSource.APP];
 * - `app:dawn_light` -> bundled melody;
 * - `system:content://...` -> Android ringtone;
 * - `user:content://...` -> user's own audio file.
 */
data class AlarmSoundRef(
    val source: AlarmSoundSource,
    val identifier: String,
) {
    val storageValue: String
        get() = when (source) {
            AlarmSoundSource.APP -> identifier
            AlarmSoundSource.SYSTEM -> "$SYSTEM_PREFIX$identifier"
            AlarmSoundSource.USER -> "$USER_PREFIX$identifier"
        }

    companion object {
        private const val SYSTEM_PREFIX = "system:"
        private const val USER_PREFIX = "user:"
        private const val APP_PREFIX = "app:"

        fun app(key: String): AlarmSoundRef = AlarmSoundRef(AlarmSoundSource.APP, key)

        fun system(uri: String): AlarmSoundRef = AlarmSoundRef(AlarmSoundSource.SYSTEM, uri)

        fun user(uri: String): AlarmSoundRef = AlarmSoundRef(AlarmSoundSource.USER, uri)

        /**
         * Never throws: an empty or malformed stored value becomes the default
         * bundled melody instead of leaving an alarm without any sound.
         */
        fun decode(stored: String?): AlarmSoundRef {
            val value = stored?.trim().orEmpty()
            if (value.isEmpty()) return app(BuiltInAlarmSounds.DEFAULT_KEY)
            return when {
                value.startsWith(SYSTEM_PREFIX) ->
                    value.substring(SYSTEM_PREFIX.length).takeIf { it.isNotBlank() }
                        ?.let(::system) ?: app(BuiltInAlarmSounds.DEFAULT_KEY)
                value.startsWith(USER_PREFIX) ->
                    value.substring(USER_PREFIX.length).takeIf { it.isNotBlank() }
                        ?.let(::user) ?: app(BuiltInAlarmSounds.DEFAULT_KEY)
                value.startsWith(APP_PREFIX) ->
                    value.substring(APP_PREFIX.length).takeIf { it.isNotBlank() }
                        ?.let(::app) ?: app(BuiltInAlarmSounds.DEFAULT_KEY)
                else -> app(value)
            }
        }
    }
}

enum class SoundCharacter { CALM, GRADUAL, STANDARD, LOUD }

data class BuiltInSound(
    val key: String,
    val title: String,
    val character: SoundCharacter,
    val description: String,
)

/**
 * Bundled, offline melodies. Keys are stable persisted identifiers: never
 * rename one, only append new entries so existing alarms keep their sound.
 */
object BuiltInAlarmSounds {
    const val DEFAULT_KEY = "dawn_light"

    val all: List<BuiltInSound> = listOf(
        BuiltInSound(
            key = "dawn_light",
            title = "Рассвет",
            character = SoundCharacter.CALM,
            description = "Мягкие тёплые аккорды, спокойное начало",
        ),
        BuiltInSound(
            key = "soft_rain",
            title = "Тихий дождь",
            character = SoundCharacter.CALM,
            description = "Ровный шум дождя без резких звуков",
        ),
        BuiltInSound(
            key = "morning_bells",
            title = "Утренние колокола",
            character = SoundCharacter.STANDARD,
            description = "Классические колокольчики будильника",
        ),
        BuiltInSound(
            key = "gentle_chimes",
            title = "Мягкие переливы",
            character = SoundCharacter.GRADUAL,
            description = "Постепенно проявляющиеся переливы",
        ),
        BuiltInSound(
            key = "bright_bell",
            title = "Яркий звон",
            character = SoundCharacter.LOUD,
            description = "Более заметный и настойчивый сигнал",
        ),
    )

    private val byKey = all.associateBy { it.key }

    fun find(key: String): BuiltInSound? = byKey[key]

    fun characterTitle(character: SoundCharacter): String = when (character) {
        SoundCharacter.CALM -> "Спокойная"
        SoundCharacter.GRADUAL -> "Постепенная"
        SoundCharacter.STANDARD -> "Обычная"
        SoundCharacter.LOUD -> "Громкая"
    }
}
