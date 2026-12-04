package ru.sonnyritm.app.presentation

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.alarm.AlarmService
import ru.sonnyritm.app.core.permissions.PermissionHelper
import ru.sonnyritm.app.core.permissions.PermissionState
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import ru.sonnyritm.app.domain.model.HealthAvailability
import ru.sonnyritm.app.domain.model.Recommendation
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepStats
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.model.Wellbeing
import ru.sonnyritm.app.domain.usecase.SleepAnalytics
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class AppUiState(
    val settings: UserSettings = UserSettings(),
    val nights: List<SleepNight> = emptyList(),
    val lastNight: SleepNight? = null,
    val alarms: List<Alarm> = emptyList(),
    val wellbeing: List<Wellbeing> = emptyList(),
    val permissions: PermissionState = PermissionState(false, false, false),
    val healthAvailability: HealthAvailability = HealthAvailability.NOT_INSTALLED,
    val statsWeek: SleepStats = SleepStats(),
    val statsMonth: SleepStats = SleepStats(),
    val recommendations: List<Recommendation> = emptyList(),
    val nextAlarm: Instant? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SleepRhythmApp
    private val container = app.container
    private val _ui = MutableStateFlow(AppUiState())
    val ui: StateFlow<AppUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            container.settingsRepository.settings.collect { settings ->
                _ui.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            container.sleepRepository.observeNights().collect { nights ->
                recompute(nights = nights, wellbeing = _ui.value.wellbeing)
            }
        }
        viewModelScope.launch {
            container.wellbeingRepository.observeAll().collect { wellbeing ->
                recompute(nights = _ui.value.nights, wellbeing = wellbeing)
            }
        }
        viewModelScope.launch {
            container.alarmRepository.observeAlarms().collect { alarms ->
                refreshAlarms(alarms)
            }
        }
        refreshPermissions()
        refreshHealth()
        viewModelScope.launch {
            val settings = container.currentSettings()
            if (settings.useAutomaticTracking) container.detectAndSave()
        }
    }

    private fun recompute(nights: List<SleepNight>, wellbeing: List<Wellbeing>) {
        val today = LocalDate.now()
        val week = SleepAnalytics.stats(nights, wellbeing, today.minusDays(6), today)
        val month = SleepAnalytics.stats(nights, wellbeing, today.minusDays(29), today)
        _ui.update {
            it.copy(
                nights = nights,
                lastNight = nights.firstOrNull(),
                wellbeing = wellbeing,
                statsWeek = week,
                statsMonth = month,
                recommendations = SleepAnalytics.recommendations(week, it.settings.teenMode),
            )
        }
    }

    private fun refreshAlarms(alarms: List<Alarm>) {
        val now = Instant.now()
        _ui.update {
            it.copy(
                alarms = alarms,
                nextAlarm = alarms.filter { a -> a.enabled }
                    .mapNotNull { a -> AlarmMath.nextTrigger(a, now) }
                    .minOrNull(),
            )
        }
    }

    fun refreshPermissions() {
        _ui.update { it.copy(permissions = PermissionHelper.state(getApplication())) }
    }

    fun refreshHealth() {
        viewModelScope.launch {
            _ui.update { it.copy(healthAvailability = container.healthConnect.availability()) }
        }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    fun completeOnboarding() {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(onboardingComplete = true) }
        }
    }

    fun setName(name: String) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(displayName = name.take(40)) } }
    }

    fun setLatency(minutes: Int) {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(sleepLatencyMinutes = minutes.coerceIn(0, 90)) }
        }
    }

    fun setTeenMode(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(teenMode = enabled) } }
    }

    fun setAutomaticTracking(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(useAutomaticTracking = enabled) } }
    }

    fun setMorningPlan(text: String) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(morningPlan = text.take(500)) } }
    }

    fun startManualSleep() {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(manualSleepStartedAt = Instant.now().toEpochMilli()) }
            _ui.update { it.copy(message = "Начало отдыха отмечено. Не забудьте нажать «Я проснулся» утром.") }
        }
    }

    fun finishManualSleep() {
        viewModelScope.launch {
            val settings = container.currentSettings()
            val start = settings.manualSleepStartedAt?.let(Instant::ofEpochMilli)
                ?: Instant.now().minusSeconds(8 * 3600)
            container.saveManualSleep(start)
            container.settingsRepository.update { it.copy(manualSleepStartedAt = null) }
            _ui.update { it.copy(message = "Ночь сохранена. Это ручная отметка, а не автоматическое измерение.") }
        }
    }

    fun detectNow() {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            val saved = container.detectAndSave()
            _ui.update {
                it.copy(
                    busy = false,
                    message = if (saved) "Найдена новая ночь по системным событиям экрана." else
                        "Новых достоверных данных нет. Можно отметить сон вручную.",
                )
            }
        }
    }

    fun saveAlarm(alarm: Alarm) {
        viewModelScope.launch {
            val id = container.alarmRepository.saveAlarm(alarm)
            val saved = alarm.copy(id = if (id > 0) id else alarm.id)
            val outcome = container.alarmScheduler.schedule(saved)
            // If the user changed or disabled the alarm that is ringing right
            // now, stop the old playback instead of leaving stale audio.
            if (!saved.enabled || AlarmService.currentAlarmId == saved.id) stopAlarmPlayback()
            _ui.update { it.copy(message = outcome.warning ?: "Будильник сохранён") }
        }
    }

    fun deleteAlarm(id: Long) {
        viewModelScope.launch {
            container.alarmScheduler.cancel(id)
            container.alarmRepository.deleteAlarm(id)
            stopAlarmPlayback()
        }
    }

    fun toggleAlarm(alarm: Alarm, enabled: Boolean) {
        viewModelScope.launch {
            container.alarmRepository.setEnabled(alarm.id, enabled)
            val updated = container.alarmRepository.getAlarm(alarm.id)
            if (enabled && updated != null) {
                val outcome = container.alarmScheduler.schedule(updated)
                if (outcome.warning != null) _ui.update { it.copy(message = outcome.warning) }
            } else {
                container.alarmScheduler.cancel(alarm.id)
                stopAlarmPlayback()
            }
        }
    }

    private fun stopAlarmPlayback() {
        val appContext = getApplication<Application>()
        appContext.stopService(Intent(appContext, AlarmService::class.java))
    }

    fun saveWellbeing(score: Int, note: String = "") {
        viewModelScope.launch {
            container.wellbeingRepository.save(Wellbeing(LocalDate.now(), score, note.take(200)))
            _ui.update { it.copy(message = "Самочувствие сохранено") }
        }
    }

    fun importHealth() {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            val ok = runCatching { container.importHealthSleep() }.getOrDefault(false)
            container.settingsRepository.update { it.copy(healthConnectEnabled = ok) }
            _ui.update {
                it.copy(
                    busy = false,
                    message = if (ok) "Сон импортирован из Health Connect. Источник указан в истории." else
                        "Не удалось импортировать данные. Проверьте разрешение Health Connect и наличие записей.",
                )
            }
        }
    }

    fun editNight(id: Long, bedText: String, wakeText: String) {
        viewModelScope.launch {
            try {
                val night = _ui.value.nights.firstOrNull { it.id == id } ?: return@launch
                val bedTime = LocalTime.parse(bedText.trim())
                var wakeTime = LocalTime.parse(wakeText.trim())
                var bed = night.date.atTime(bedTime).atZone(ZoneId.systemDefault()).toInstant()
                var wake = night.date.atTime(wakeTime).atZone(ZoneId.systemDefault()).toInstant()
                if (!wake.isAfter(bed)) wake = wake.plusSeconds(24 * 3600)
                container.sleepRepository.updateNightTimes(id, bed, wake)
                _ui.update { it.copy(message = "Время сна исправлено вручную") }
            } catch (_: Exception) {
                _ui.update { it.copy(message = "Введите время в формате ЧЧ:ММ") }
            }
        }
    }

    fun deleteNight(id: Long) {
        viewModelScope.launch { container.sleepRepository.deleteNight(id) }
    }
}
