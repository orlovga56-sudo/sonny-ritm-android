package ru.sonnyritm.app.core.alarm

import android.util.Log
import ru.sonnyritm.app.domain.repository.AlarmFireJournalRepository
import java.time.Instant

/**
 * Repairs the journal after a process death, reboot or app update.
 *
 * - an occurrence that never reached confirmed playback is re-armed through the
 *   bounded retry scheduler (only once per app start, never in a loop);
 * - a row that claims to be ringing long after the fact is closed instead of
 *   making the next alarm wait forever;
 * - old rows are pruned so diagnostics stay small.
 */
class AlarmFireRecovery(
    private val journal: AlarmFireJournalRepository,
    private val retryScheduler: AlarmRetryScheduler,
) {
    suspend fun recover(now: Instant = Instant.now()) {
        val unfinished = runCatching { journal.unfinished() }
            .onFailure { Log.e(TAG, "Could not read unfinished alarm events", it) }
            .getOrDefault(emptyList())
        unfinished.forEach { event ->
            val age = now.toEpochMilli() - event.updatedAt
            if (age > MAX_RECOVERY_AGE_MS) {
                journal.transition(
                    event.eventKey,
                    AlarmFireState.FAILED,
                    "Событие не было завершено и устарело",
                    force = true,
                )
                return@forEach
            }
            if (AlarmFirePolicy.canRetry(event)) {
                // Re-arm only; the retry receiver validates the alarm again and
                // respects the attempt budget, so a crash cannot cause a loop.
                retryScheduler.arm(event, RECOVERY_DELAY_MS, now)
                Log.w(TAG, "Re-armed unfinished event ${event.eventKey} (${event.state})")
            } else {
                journal.transition(
                    event.eventKey,
                    AlarmFireState.FAILED,
                    "Незавершённое событие без оставшихся попыток",
                    force = true,
                )
            }
        }
        // A process that died while ringing cannot still be ringing now.
        runCatching { journal.ringingBefore(now.minusMillis(STALE_RINGING_AGE_MS)) }
            .getOrDefault(emptyList())
            .forEach { event ->
                journal.transition(
                    event.eventKey,
                    AlarmFireState.COMPLETED,
                    "Восстановлено после перезапуска приложения",
                    force = true,
                )
            }
        runCatching { journal.prune(KEEP_ROWS) }
            .onFailure { Log.w(TAG, "Could not prune the alarm journal", it) }
    }

    private companion object {
        const val TAG = "AlarmFireRecovery"
        const val MAX_RECOVERY_AGE_MS = 60 * 60 * 1000L
        const val STALE_RINGING_AGE_MS = 2 * 60 * 1000L
        const val RECOVERY_DELAY_MS = 3_000L
        const val KEEP_ROWS = 80
    }
}
