package ru.sonnyritm.app.core.alarm

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.first
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.domain.model.AlarmMath
import ru.sonnyritm.app.domain.model.SleepPlan
import ru.sonnyritm.app.domain.model.SleepPlanCalculator
import ru.sonnyritm.app.domain.model.WeeklySleepPlan
import java.time.Instant
import java.time.ZoneId

/**
 * Rebuilds the one-shot evening reminder from persisted settings and the next
 * enabled alarm. The reminder exists only in AlarmManager memory, so every
 * event that invalidates absolute triggers (reboot, app update, manual clock
 * change, time-zone switch) must call this to restore it.
 */
object EveningReminderRestorer {
    private const val TAG = "EveningReminder"

    /**
     * Pure part of the decision: the reminder trigger for the next alarm under
     * the given settings, or null when nothing should be scheduled. Exposed so
     * the rules can be unit-tested without AlarmManager.
     */
    fun triggerEpochMs(
        nextAlarm: Instant?,
        sharedPlan: SleepPlan,
        weekly: WeeklySleepPlan,
        zone: ZoneId = ZoneId.systemDefault(),
        now: Instant = Instant.now(),
    ): Long? {
        val wake = nextAlarm ?: return null
        val plan = SleepPlanCalculator.planForWake(wake, weekly, sharedPlan, zone)
        if (!plan.eveningReminderEnabled) return null
        val bedtime = SleepPlanCalculator.bedtime(wake, plan.desiredSleepMinutes, plan.bedtimeMinutes, zone)
        return SleepPlanCalculator.reminderTriggerEpochMs(bedtime, plan.eveningReminderMinutesBeforeSleep, now)
    }

    suspend fun restore(context: Context) {
        val app = context.applicationContext as? SleepRhythmApp ?: return
        try {
            val settings = app.container.settingsRepository.settings.first()
            val now = Instant.now()
            val next = app.container.alarmRepository.getAlarms()
                .filter { it.enabled }
                .mapNotNull { AlarmMath.nextTrigger(it, now) }
                .minOrNull()
            val trigger = triggerEpochMs(next, settings.sharedSleepPlan, settings.weeklySleepPlan, now = now)
            if (trigger != null) {
                val plan = SleepPlanCalculator.planForWake(next!!, settings.weeklySleepPlan, settings.sharedSleepPlan)
                val bedtime = SleepPlanCalculator.bedtime(next, plan.desiredSleepMinutes, plan.bedtimeMinutes)
                SleepReminder.schedule(context, trigger, bedtime.toEpochMilli())
            } else {
                SleepReminder.cancel(context)
            }
        } catch (e: Exception) {
            // Never swallow silently: a missing reminder is a user-visible defect.
            Log.e(TAG, "Failed to restore the evening reminder", e)
        }
    }
}
