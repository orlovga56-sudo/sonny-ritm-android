package ru.sonnyritm.app.presentation

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.alarm.AlarmService
import ru.sonnyritm.app.core.alarm.SleepReminder
import ru.sonnyritm.app.core.permissions.PermissionHelper
import ru.sonnyritm.app.core.permissions.PermissionState
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import ru.sonnyritm.app.domain.model.DaySleepPlan
import ru.sonnyritm.app.domain.model.HealthAvailability
import ru.sonnyritm.app.domain.model.HealthImportStatus
import ru.sonnyritm.app.domain.model.Recommendation
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepPlan
import ru.sonnyritm.app.domain.model.SleepPlanCalculator
import ru.sonnyritm.app.domain.model.SleepStats
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.model.Wellbeing
import ru.sonnyritm.app.domain.usecase.SleepAnalytics
import ru.sonnyritm.app.domain.usecase.SleepEditCalculator
import ru.sonnyritm.app.domain.usecase.SleepEditResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

data class AppUiState(
    val settings: UserSettings = UserSettings(),
    val nights: List<SleepNight> = emptyList(),
    val lastNight: SleepNight? = null,
    val alarms: List<Alarm> = emptyList(),
    val wellbeing: List<Wellbeing> = emptyList(),
    val permissions: PermissionState = PermissionState(false, false, false),
    val healthAvailability: HealthAvailability = HealthAvailability.NOT_INSTALLED,
    val healthSleepPermissionGranted: Boolean = false,
    val statsWeek: SleepStats = SleepStats(),
    val statsMonth: SleepStats = SleepStats(),
    val recommendations: List<Recommendation> = emptyList(),
    val nextAlarm: Instant? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** Non-null while startup recovery failed and new writes are blocked. */
    val startupBlockedMessage: String? = null,
    /** Recent durable alarm fire events, newest first. */
    val fireEvents: List<ru.sonnyritm.app.core.alarm.AlarmFireEvent> = emptyList(),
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
                // A changed plan (duration, bedtime override, reminder toggle or
                // lead time) must re-plan the evening reminder immediately,
                // never from a stale DataStore snapshot.
                refreshEveningReminder(settings)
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
        viewModelScope.launch {
            _ui.update { it.copy(fireEvents = container.alarmFireJournal.recent(15)) }
        }
        refreshPermissions()
        refreshHealth()
        viewModelScope.launch {
            container.startupState.collect { startup ->
                if (startup is ru.sonnyritm.app.AppStartupState.RecoveryBlocked) {
                    _ui.update {
                        it.copy(
                            startupBlockedMessage = startup.message,
                            message = "Восстановление данных не завершено. Новые записи заблокированы до безопасной повторной попытки.",
                        )
                    }
                } else {
                    _ui.update { it.copy(startupBlockedMessage = null) }
                }
            }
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
        val next = alarms.filter { a -> a.enabled }
            .mapNotNull { a -> AlarmMath.nextTrigger(a, now) }
            .minOrNull()
        // Kept outside the UI state so the reminder is planned from the alarm
        // list that was just observed, never from a snapshot that lags one
        // emission behind the alarm flow.
        latestNextAlarm = next
        _ui.update {
            it.copy(
                alarms = alarms,
                nextAlarm = next,
            )
        }
        refreshEveningReminder(_ui.value.settings)
    }

    /** The next enabled alarm as last computed by [refreshAlarms]. */
    private var latestNextAlarm: Instant? = null

    /**
     * Recalculates the evening reminder from the current sleep plan and the next
     * enabled alarm. Runs whenever alarms or settings change so a new wake time
     * or a new plan is reflected without a restart. The caller passes the
     * settings snapshot it just observed, so no stale DataStore state is used.
     */
    private fun refreshEveningReminder(settings: UserSettings) {
        val appContext = getApplication<Application>()
        val nextAlarm = latestNextAlarm
        val plan = nextAlarm?.let { settings.sleepPlanFor(it) }
        if (settings.eveningReminderEnabled && nextAlarm != null && plan != null && plan.eveningReminderEnabled) {
            val bedtime = SleepPlanCalculator.bedtime(nextAlarm, plan.desiredSleepMinutes, plan.bedtimeMinutes)
            SleepReminder.scheduleTonight(
                appContext,
                bedtime.toEpochMilli(),
                plan.eveningReminderMinutesBeforeSleep,
            )
        } else {
            SleepReminder.cancel(appContext)
        }
    }

    fun refreshPermissions() {
        _ui.update { it.copy(permissions = PermissionHelper.state(getApplication())) }
    }

    /** Refreshes the durable alarm-fire journal shown in the diagnostics. */
    fun refreshAlarmEvents() {
        viewModelScope.launch {
            _ui.update { it.copy(fireEvents = container.alarmFireJournal.recent(15)) }
        }
    }

    fun refreshDiagnostics() {
        refreshAlarmEvents()
        refreshPermissions()
        refreshHealth()
    }

    fun refreshHealth() {
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    healthAvailability = container.healthConnect.availability(),
                    healthSleepPermissionGranted = container.healthConnect.sleepPermissionGranted(),
                )
            }
        }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    fun retryStartupRecovery() {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            val result = container.retryStartup()
            _ui.update {
                it.copy(
                    busy = false,
                    message = when (result) {
                        is ru.sonnyritm.app.AppStartupState.RecoveryBlocked ->
                            "Повторная попытка не удалась: ${result.message}"
                        else -> "Восстановление завершено. Можно продолжать работу."
                    },
                )
            }
        }
    }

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

    /** Global defaults apply only to alarms created afterwards. */
    fun setAlarmDefaults(soundKey: String, volume: Float, louder: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.update {
                it.copy(
                    alarmDefaultSoundKey = soundKey,
                    alarmDefaultVolume = volume.coerceIn(0f, 1f),
                    alarmDefaultLouder = louder,
                )
            }
        }
    }

    fun setAlarmDefaultFallback(soundKey: String) {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(alarmDefaultFallbackSoundKey = soundKey) }
        }
    }

    /**
     * Personal sleep preparation plan. The bedtime itself is derived from the
     * next enabled alarm (or taken from the user override); this method only
     * stores the plan values.
     */
    fun setSleepPlan(
        desiredMinutes: Int,
        bedtimeMinutes: Int?,
        eveningReminderEnabled: Boolean,
        eveningReminderMinutesBeforeSleep: Int,
    ) {
        viewModelScope.launch {
            container.settingsRepository.update {
                it.copy(
                    sleepPlanDesiredMinutes = desiredMinutes.coerceIn(240, 600),
                    sleepPlanBedtimeMinutes = bedtimeMinutes?.takeIf { it in 0..1439 },
                    eveningReminderEnabled = eveningReminderEnabled,
                    eveningReminderMinutesBeforeSleep = eveningReminderMinutesBeforeSleep.coerceIn(0, 120),
                )
            }
        }
        // Bedtime may shift with the new plan; reschedule the one-shot reminder
        // from the freshly saved values (the settings flow will also fire, but
        // this keeps the result independent of the DataStore round-trip).
        refreshEveningReminder(
            _ui.value.settings.copy(
                sleepPlanDesiredMinutes = desiredMinutes.coerceIn(240, 600),
                sleepPlanBedtimeMinutes = bedtimeMinutes?.takeIf { it in 0..1439 },
                eveningReminderEnabled = eveningReminderEnabled,
                eveningReminderMinutesBeforeSleep = eveningReminderMinutesBeforeSleep.coerceIn(0, 120),
            ),
        )
    }

    fun saveSleepPlan(plan: SleepPlan) {
        setSleepPlan(
            desiredMinutes = plan.desiredSleepMinutes,
            bedtimeMinutes = plan.bedtimeMinutes,
            eveningReminderEnabled = plan.eveningReminderEnabled,
            eveningReminderMinutesBeforeSleep = plan.eveningReminderMinutesBeforeSleep,
        )
    }

    /**
     * Per-weekday override of the shared plan. Passing an empty [DaySleepPlan]
     * clears the override so that day inherits the shared plan again (the
     * v1.4.4/v1.4.5 behaviour). The reminder is re-planned because the bedtime
     * of the coming evening may have changed.
     */
    fun setDaySleepPlan(isoDayOfWeek: Int, plan: DaySleepPlan) {
        require(isoDayOfWeek in 1..7) { "ISO day of week must be 1..7" }
        val sanitized = DaySleepPlan(
            desiredSleepMinutes = plan.desiredSleepMinutes?.coerceIn(240, 600),
            bedtimeMinutes = plan.bedtimeMinutes?.takeIf { it in 0..1439 },
            eveningReminderEnabled = plan.eveningReminderEnabled,
            eveningReminderMinutesBeforeSleep = plan.eveningReminderMinutesBeforeSleep?.coerceIn(0, 120),
        )
        val newWeekly = _ui.value.settings.weeklySleepPlan.with(isoDayOfWeek, sanitized)
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(weeklySleepPlan = newWeekly) }
        }
        refreshEveningReminder(_ui.value.settings.copy(weeklySleepPlan = newWeekly))
    }

    /** Removes the per-weekday override so the day inherits the shared plan. */
    fun clearDaySleepPlan(isoDayOfWeek: Int) = setDaySleepPlan(isoDayOfWeek, DaySleepPlan())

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
            val outcome = container.detectAndSave()
            _ui.update {
                it.copy(
                    busy = false,
                    message = when {
                        outcome.saved -> "Найдена новая ночь по системным событиям экрана."
                        outcome.alreadyRecorded -> outcome.reason
                        else -> outcome.reason ?: "Новых достоверных данных нет. Можно отметить сон вручную."
                    },
                )
            }
        }
    }

    fun saveAlarm(alarm: Alarm) {
        viewModelScope.launch {
            val saved = runCatching { container.alarmRepository.saveAlarm(alarm) }
                .getOrElse { error ->
                    _ui.update {
                        it.copy(message = "Не удалось сохранить будильник: ${error.message ?: "неизвестная ошибка"}.")
                    }
                    return@launch
                }
            // Schedule exactly the stored record: its scheduleRevision is newer
            // than the copy that came from the edit form.
            val outcome = container.alarmScheduler.schedule(saved)
            // If the user changed or disabled the alarm that is ringing right
            // now, stop the old playback instead of leaving stale audio. A
            // different ringing alarm is never touched.
            stopPlaybackIfRinging(saved.id)
            _ui.update { it.copy(message = outcome.warning ?: "Будильник сохранён") }
        }
    }

    fun deleteAlarm(id: Long) {
        viewModelScope.launch {
            container.alarmScheduler.cancel(id)
            container.alarmRepository.deleteAlarm(id)
            stopPlaybackIfRinging(id)
        }
    }

    fun toggleAlarm(alarm: Alarm, enabled: Boolean) {
        viewModelScope.launch {
            val updated = container.alarmRepository.setEnabledByUser(alarm.id, enabled)
            if (enabled && updated != null) {
                val outcome = container.alarmScheduler.schedule(updated)
                if (outcome.warning != null) _ui.update { it.copy(message = outcome.warning) }
            } else {
                container.alarmScheduler.cancel(alarm.id)
                stopPlaybackIfRinging(alarm.id)
            }
        }
    }

    /** Stops the service only when [alarmId] is the session that is ringing. */
    private fun stopPlaybackIfRinging(alarmId: Long) {
        if (AlarmService.currentAlarmId != alarmId) return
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
            val outcome = container.importHealthSleep()
            val success = outcome.status == HealthImportStatus.IMPORTED || outcome.status == HealthImportStatus.UPDATED
            if (success) {
                container.settingsRepository.update { it.copy(healthConnectEnabled = true) }
            }
            val message = when (outcome.status) {
                HealthImportStatus.IMPORTED -> {
                    val imported = outcome.import
                    if (imported?.hasStages == true) {
                        "Сон импортирован из Health Connect. Длительность рассчитана по стадиям сна."
                    } else {
                        "Импортировано время в постели: источник не передал стадии сна, продолжительность сна неизвестна."
                    }
                }
                HealthImportStatus.UPDATED -> "Запись за эту ночь обновлена данными Health Connect."
                HealthImportStatus.SKIPPED -> outcome.reason ?: "Импорт пропущен, чтобы не перезаписать ваши данные."
                HealthImportStatus.NO_DATA -> outcome.reason ?: "Health Connect не содержит завершённой записи за прошлую ночь."
                HealthImportStatus.NOT_AVAILABLE -> outcome.reason ?: "Health Connect недоступен."
            }
            _ui.update {
                it.copy(
                    busy = false,
                    message = message,
                )
            }
        }
    }

    fun editNight(id: Long, bedText: String, wakeText: String) {
        viewModelScope.launch {
            val night = _ui.value.nights.firstOrNull { it.id == id }
            if (night == null) {
                _ui.update { it.copy(message = "Запись не найдена. Обновите историю.") }
                return@launch
            }
            when (val result = SleepEditCalculator.edit(night, bedText, wakeText)) {
                is SleepEditResult.Success -> {
                    runCatching { container.sleepRepository.updateNight(result.night) }
                        .onSuccess {
                            val minutes = result.night.estimatedSleepMinutes
                            val duration = minutes?.let { value ->
                                val h = value / 60
                                val m = value % 60
                                if (h > 0) "$h ч $m мин" else "$m мин"
                            }
                            _ui.update {
                                it.copy(
                                    message = if (duration != null) {
                                        "Время исправлено вручную. Продолжительность пересчитана: $duration."
                                    } else {
                                        "Время исправлено вручную. Обновлено время в постели."
                                    },
                                )
                            }
                        }
                        .onFailure {
                            _ui.update { it.copy(message = "Не удалось сохранить исправление. Попробуйте ещё раз.") }
                        }
                }
                is SleepEditResult.Error -> _ui.update { it.copy(message = result.message) }
            }
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            val result = container.backupManager.writeTo(uri)
            _ui.update {
                it.copy(
                    busy = false,
                    message = result.fold(
                        onSuccess = { "Резервная копия сохранена в выбранный файл." },
                        onFailure = { error ->
                            "Не удалось сохранить резервную копию: ${error.message ?: "неизвестная ошибка"}."
                        },
                    ),
                )
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            if (container.startupState.value is ru.sonnyritm.app.AppStartupState.RecoveryBlocked) {
                _ui.update {
                    it.copy(message = "Импорт запрещён: сначала завершите восстановление данных.")
                }
                return@launch
            }
            _ui.update { it.copy(busy = true) }
            val result = container.backupManager.importFrom(uri)
            result.onSuccess { container.rescheduleAlarms() }
            _ui.update {
                it.copy(
                    busy = false,
                    message = result.fold(
                        onSuccess = { summary ->
                            "Восстановлено: ночей ${summary.nightsImported}, будильников ${summary.alarmsImported}, " +
                                "самочувствий ${summary.wellbeingImported}. " +
                                "Пропущено дубликатов: ${summary.nightsSkipped + summary.alarmsSkipped + summary.wellbeingSkipped}."
                        },
                        onFailure = { error ->
                            "Резервная копия не восстановлена, данные не изменены: " +
                                "${error.message ?: "некорректная резервная копия"}."
                        },
                    ),
                )
            }
        }
    }

    fun deleteNight(id: Long) {
        viewModelScope.launch { container.sleepRepository.deleteNight(id) }
    }
}
