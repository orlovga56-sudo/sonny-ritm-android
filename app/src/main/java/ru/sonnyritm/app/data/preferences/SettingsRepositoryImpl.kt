package ru.sonnyritm.app.data.preferences

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.model.WeeklySleepPlan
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
        val alarmDefaultFallbackSound = stringPreferencesKey("alarm_default_fallback_sound")
        val sleepPlanDesired = intPreferencesKey("sleep_plan_desired_minutes")
        val sleepPlanBedtime = intPreferencesKey("sleep_plan_bedtime_minutes")
        val eveningReminderEnabled = booleanPreferencesKey("evening_reminder_enabled")
        val eveningReminderMinutesBeforeSleep = intPreferencesKey("evening_reminder_minutes_before_sleep")
        val weeklySleepPlan = stringPreferencesKey("weekly_sleep_plan")
    }

    override val settings: Flow<UserSettings> = context.sleepRhythmDataStore.data
        // A corrupted preferences file (crash during a write, full storage, a
        // broken vendor DataStore implementation) must not crash the whole UI:
        // fall back to defaults and report the problem in logcat. The same
        // fallbacks are already used for every missing key below.
        .catch { error ->
            if (error is IOException) {
                Log.e("SettingsRepository", "Settings DataStore is unreadable; using defaults", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { p ->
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
            alarmDefaultFallbackSoundKey = p[Keys.alarmDefaultFallbackSound] ?: UserSettings().alarmDefaultFallbackSoundKey,
            sleepPlanDesiredMinutes = p[Keys.sleepPlanDesired] ?: 480,
            sleepPlanBedtimeMinutes = p[Keys.sleepPlanBedtime],
            eveningReminderEnabled = p[Keys.eveningReminderEnabled] ?: false,
            eveningReminderMinutesBeforeSleep = p[Keys.eveningReminderMinutesBeforeSleep] ?: 10,
            // Missing key (v1.4.4/v1.4.5 install) → empty plan → every day inherits the shared plan.
            weeklySleepPlan = WeeklySleepPlan.decode(p[Keys.weeklySleepPlan]),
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
                alarmDefaultFallbackSoundKey = p[Keys.alarmDefaultFallbackSound] ?: UserSettings().alarmDefaultFallbackSoundKey,
                sleepPlanDesiredMinutes = p[Keys.sleepPlanDesired] ?: 480,
                sleepPlanBedtimeMinutes = p[Keys.sleepPlanBedtime],
                eveningReminderEnabled = p[Keys.eveningReminderEnabled] ?: false,
                eveningReminderMinutesBeforeSleep = p[Keys.eveningReminderMinutesBeforeSleep] ?: 10,
                weeklySleepPlan = WeeklySleepPlan.decode(p[Keys.weeklySleepPlan]),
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
            p[Keys.alarmDefaultFallbackSound] = new.alarmDefaultFallbackSoundKey
            p[Keys.sleepPlanDesired] = new.sleepPlanDesiredMinutes
            // A cleared manual bedtime must really disappear, otherwise it can never be unset.
            new.sleepPlanBedtimeMinutes?.let { p[Keys.sleepPlanBedtime] = it } ?: p.remove(Keys.sleepPlanBedtime)
            p[Keys.eveningReminderEnabled] = new.eveningReminderEnabled
            p[Keys.eveningReminderMinutesBeforeSleep] = new.eveningReminderMinutesBeforeSleep
            val encodedPlan = new.weeklySleepPlan.encode()
            if (encodedPlan.isEmpty()) p.remove(Keys.weeklySleepPlan) else p[Keys.weeklySleepPlan] = encodedPlan
            if (new.manualSleepStartedAt == null) p.remove(Keys.manualStart) else p[Keys.manualStart] = new.manualSleepStartedAt
        }
    }
}
