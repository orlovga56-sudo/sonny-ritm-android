package ru.sonnyritm.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.repository.SettingsRepository

val Context.sleepRhythmDataStore by preferencesDataStore(name = "sleep_rhythm_settings")

class SettingsRepositoryImpl(private val context: Context) : SettingsRepository {
    private object Keys {
        val onboarding = booleanPreferencesKey("onboarding_complete")
        val name = stringPreferencesKey("display_name")
        val latency = intPreferencesKey("sleep_latency_minutes")
        val teen = booleanPreferencesKey("teen_mode")
        val manualStart = longPreferencesKey("manual_sleep_started_at")
        val health = booleanPreferencesKey("health_connect_enabled")
        val auto = booleanPreferencesKey("automatic_tracking")
        val plan = stringPreferencesKey("morning_plan")
        val alarmDefaultSound = stringPreferencesKey("alarm_default_sound")
        val alarmDefaultVolume = floatPreferencesKey("alarm_default_volume")
        val alarmDefaultLouder = booleanPreferencesKey("alarm_default_louder")
    }

    override val settings: Flow<UserSettings> = context.sleepRhythmDataStore.data.map { p ->
        UserSettings(
            onboardingComplete = p[Keys.onboarding] ?: false,
            displayName = p[Keys.name] ?: "",
            sleepLatencyMinutes = p[Keys.latency] ?: 15,
            teenMode = p[Keys.teen] ?: false,
            manualSleepStartedAt = p[Keys.manualStart],
            healthConnectEnabled = p[Keys.health] ?: false,
            useAutomaticTracking = p[Keys.auto] ?: true,
            morningPlan = p[Keys.plan] ?: "",
            alarmDefaultSoundKey = p[Keys.alarmDefaultSound] ?: UserSettings().alarmDefaultSoundKey,
            alarmDefaultVolume = (p[Keys.alarmDefaultVolume] ?: UserSettings().alarmDefaultVolume).coerceIn(0f, 1f),
            alarmDefaultLouder = p[Keys.alarmDefaultLouder] ?: false,
        )
    }

    override suspend fun update(transform: (UserSettings) -> UserSettings) {
        context.sleepRhythmDataStore.edit { p ->
            val old = UserSettings(
                onboardingComplete = p[Keys.onboarding] ?: false,
                displayName = p[Keys.name] ?: "",
                sleepLatencyMinutes = p[Keys.latency] ?: 15,
                teenMode = p[Keys.teen] ?: false,
                manualSleepStartedAt = p[Keys.manualStart],
                healthConnectEnabled = p[Keys.health] ?: false,
                useAutomaticTracking = p[Keys.auto] ?: true,
                morningPlan = p[Keys.plan] ?: "",
                alarmDefaultSoundKey = p[Keys.alarmDefaultSound] ?: UserSettings().alarmDefaultSoundKey,
                alarmDefaultVolume = (p[Keys.alarmDefaultVolume] ?: UserSettings().alarmDefaultVolume).coerceIn(0f, 1f),
                alarmDefaultLouder = p[Keys.alarmDefaultLouder] ?: false,
            )
            val new = transform(old)
            p[Keys.onboarding] = new.onboardingComplete
            p[Keys.name] = new.displayName
            p[Keys.latency] = new.sleepLatencyMinutes
            p[Keys.teen] = new.teenMode
            p[Keys.health] = new.healthConnectEnabled
            p[Keys.auto] = new.useAutomaticTracking
            p[Keys.plan] = new.morningPlan
            p[Keys.alarmDefaultSound] = new.alarmDefaultSoundKey
            p[Keys.alarmDefaultVolume] = new.alarmDefaultVolume.coerceIn(0f, 1f)
            p[Keys.alarmDefaultLouder] = new.alarmDefaultLouder
            if (new.manualSleepStartedAt == null) p.remove(Keys.manualStart) else p[Keys.manualStart] = new.manualSleepStartedAt
        }
    }
}
