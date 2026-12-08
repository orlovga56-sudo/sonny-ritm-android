package ru.sonnyritm.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "sleep_nights",
    indices = [Index(value = ["nightDate"], unique = true)],
)
data class SleepNightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nightDate: String,
    val bedTime: Long,
    val wakeTime: Long,
    val lastActivity: Long?,
    val inactivityMinutes: Int,
    val estimatedSleepMinutes: Int?,
    val awakenings: Int,
    val confidence: String,
    val source: String,
    val note: String,
    val deepSleepMinutes: Int? = null,
    val remSleepMinutes: Int? = null,
    val lightSleepMinutes: Int? = null,
    @ColumnInfo(defaultValue = "0") val manuallyEdited: Boolean = false,
)

@Entity(
    tableName = "sleep_intervals",
    foreignKeys = [
        ForeignKey(
            entity = SleepNightEntity::class,
            parentColumns = ["id"],
            childColumns = ["nightId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("nightId")],
)
data class SleepIntervalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nightId: Long,
    val start: Long,
    val end: Long,
)

data class SleepNightWithIntervals(
    @androidx.room.Embedded val night: SleepNightEntity,
    @Relation(parentColumn = "id", entityColumn = "nightId")
    val intervals: List<SleepIntervalEntity>,
)

@Entity(tableName = "alarms")
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int,
    val minute: Int,
    val label: String,
    val daysMask: Int,
    val soundKey: String,
    val volume: Float,
    @ColumnInfo(defaultValue = "0") val louder: Boolean = false,
    @ColumnInfo(defaultValue = "dawn_light") val fallbackSoundKey: String = "dawn_light",
    val gradual: Boolean,
    val windowMinutes: Int,
    val enabled: Boolean,
    val repeatWeekly: Boolean,
    val snoozeMinutes: Int,
    val lastTriggered: Long?,
    val scheduleRevision: Int = 0,
)

/**
 * Durable journal of one alarm occurrence: from scheduling and broadcast
 * delivery through confirmed playback up to completion or a terminal failure.
 *
 * It exists because `startForegroundService()` returning normally proves
 * nothing: the process may be killed, `startForeground()` may be refused or the
 * melody may fail to open. The journal lets the receiver retry the same event
 * safely and makes duplicates detectable after a process restart.
 */
@Entity(tableName = "alarm_fire_events")
data class AlarmFireEventEntity(
    @PrimaryKey val eventKey: String,
    val alarmId: Long,
    val scheduleRevision: Long,
    val triggerAt: Long,
    val startFull: Boolean,
    val state: String,
    val attempts: Int,
    /** True once the AlarmDao occurrence claim has been persisted for this event. */
    val claimed: Boolean,
    val lastError: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "wellbeing")
data class WellbeingEntity(
    @PrimaryKey val date: String,
    val score: Int,
    val note: String,
)

@Dao
abstract class SleepDao {
    @Transaction
    @Query("SELECT * FROM sleep_nights ORDER BY nightDate DESC")
    abstract fun observeNights(): Flow<List<SleepNightWithIntervals>>

    @Transaction
    @Query("SELECT * FROM sleep_nights ORDER BY nightDate DESC LIMIT 1")
    abstract fun observeLastNight(): Flow<SleepNightWithIntervals?>

    @Transaction
    @Query("SELECT * FROM sleep_nights WHERE nightDate = :date LIMIT 1")
    abstract suspend fun getNight(date: String): SleepNightWithIntervals?

    @Transaction
    @Query("SELECT * FROM sleep_nights WHERE nightDate BETWEEN :from AND :to ORDER BY nightDate")
    abstract suspend fun getNights(from: String, to: String): List<SleepNightWithIntervals>

    @Transaction
    @Query("SELECT * FROM sleep_nights ORDER BY nightDate DESC LIMIT 1")
    abstract suspend fun getLastNight(): SleepNightWithIntervals?

    @Transaction
    @Query("SELECT * FROM sleep_nights ORDER BY nightDate DESC")
    abstract suspend fun getAllNights(): List<SleepNightWithIntervals>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertNight(night: SleepNightEntity): Long

    @Insert
    abstract suspend fun insertIntervals(intervals: List<SleepIntervalEntity>)

    @Query("DELETE FROM sleep_nights WHERE id = :id")
    abstract suspend fun deleteNight(id: Long)

    @Query("DELETE FROM sleep_intervals WHERE nightId = :nightId")
    abstract suspend fun deleteIntervals(nightId: Long)

    @Update
    abstract suspend fun updateNight(night: SleepNightEntity)

    @Transaction
    open suspend fun saveNight(night: SleepNightEntity, intervals: List<SleepIntervalEntity>): Long {
        val id = insertNight(night)
        insertIntervals(intervals.map { it.copy(nightId = id) })
        return id
    }

    /**
     * Replaces the stored record and all of its intervals in one transaction so
     * a manual time correction can never leave stale intervals behind.
     */
    @Transaction
    open suspend fun saveEditedNight(night: SleepNightEntity, intervals: List<SleepIntervalEntity>) {
        updateNight(night)
        deleteIntervals(night.id)
        insertIntervals(intervals.map { it.copy(nightId = night.id) })
    }
}

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    fun observeAlarms(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    suspend fun getAll(): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun getById(id: Long): AlarmEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alarm: AlarmEntity): Long

    @Update
    suspend fun update(alarm: AlarmEntity)

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun delete(id: Long)

    /**
     * A real user toggle starts a new schedule generation, but only when the
     * state actually changes. The WHERE clause makes the operation atomic, so
     * a duplicate toggle cannot bump the revision twice.
     */
    @Query("UPDATE alarms SET enabled = :enabled, scheduleRevision = scheduleRevision + 1 WHERE id = :id AND enabled != :enabled")
    suspend fun setEnabledByUser(id: Long, enabled: Boolean): Int

    /**
     * Internal one-shot disable after a successful fire. It deliberately does
     * not bump scheduleRevision: the ringing session and a snooze scheduled from
     * it must remain valid. The trigger marker protects against re-entry.
     */
    @Query("UPDATE alarms SET enabled = 0 WHERE id = :id AND enabled = 1 AND scheduleRevision = :revision AND lastTriggered = :triggerAt")
    suspend fun disableAfterOneShotTrigger(id: Long, revision: Long, triggerAt: Long): Int

    /**
     * Atomically claims one scheduled occurrence. Only the first receiver for a
     * given triggerAt can observe an affected row count of 1; duplicates and
     * events older than the last handled occurrence are rejected by Room/SQLite
     * without a read-compare-write race between coroutines.
     */
    @Query(
        "UPDATE alarms SET lastTriggered = :triggerAt WHERE id = :id AND enabled = 1 " +
            "AND scheduleRevision = :revision AND (lastTriggered IS NULL OR lastTriggered < :triggerAt)"
    )
    suspend fun claimTrigger(id: Long, revision: Long, triggerAt: Long): Int

    @Query("UPDATE alarms SET lastTriggered = :at WHERE id = :id")
    suspend fun markTriggered(id: Long, at: Long)
}

/**
 * Durable journal for a backup restore that spans Room and DataStore. The row is
 * written before any user data changes and removed only after the whole restore
 * has been committed, so an app kill at any point can be recovered on startup
 * instead of leaving settings and sleep records from different states.
 */
@Entity(tableName = "backup_restore_journal")
data class BackupRestoreJournalEntity(
    @PrimaryKey val id: Int = 1,
    val phase: String,
    val previousSettings: String,
    val targetSettings: String,
    val startedAt: Long,
)

@Dao
interface BackupRestoreJournalDao {
    @Query("SELECT * FROM backup_restore_journal WHERE id = 1")
    suspend fun get(): BackupRestoreJournalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: BackupRestoreJournalEntity)

    @Query("DELETE FROM backup_restore_journal")
    suspend fun clear()
}

@Dao
interface AlarmFireEventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(event: AlarmFireEventEntity): Long

    @Query("SELECT * FROM alarm_fire_events WHERE eventKey = :eventKey")
    suspend fun get(eventKey: String): AlarmFireEventEntity?

    @Query(
        "UPDATE alarm_fire_events SET state = :state, lastError = :error, attempts = COALESCE(:attempts, attempts), updatedAt = :now " +
            "WHERE eventKey = :eventKey AND state NOT IN ('COMPLETED', 'FAILED', 'CANCELED')",
    )
    suspend fun transition(eventKey: String, state: String, error: String?, now: Long, attempts: Int?): Int

    @Query("UPDATE alarm_fire_events SET state = :state, lastError = :error, attempts = COALESCE(:attempts, attempts), updatedAt = :now WHERE eventKey = :eventKey")
    suspend fun forceTransition(eventKey: String, state: String, error: String?, now: Long, attempts: Int?): Int

    @Query(
        "UPDATE alarm_fire_events SET state = :state, attempts = attempts + 1, updatedAt = :now " +
            "WHERE eventKey = :eventKey AND state NOT IN ('COMPLETED', 'FAILED', 'CANCELED')"
    )
    suspend fun beginAttempt(eventKey: String, state: String, now: Long): Int

    @Query("SELECT * FROM alarm_fire_events WHERE eventKey = :eventKey")
    suspend fun getAfterUpdate(eventKey: String): AlarmFireEventEntity?

    @Query("UPDATE alarm_fire_events SET claimed = 1, state = :state, updatedAt = :now WHERE eventKey = :eventKey")
    suspend fun markClaimed(eventKey: String, state: String, now: Long): Int

    @Query(
        "UPDATE alarm_fire_events SET attempts = attempts + 1, state = :state, updatedAt = :now " +
            "WHERE eventKey = :eventKey",
    )
    suspend fun markAttempt(eventKey: String, state: String, now: Long): Int

    @Query(
        "SELECT * FROM alarm_fire_events WHERE state IN " +
            "('RECEIVED', 'ACCEPTED', 'SERVICE_START_REQUESTED', 'QUEUED', 'RETRY_PENDING') " +
            "ORDER BY updatedAt DESC",
    )
    suspend fun unfinished(): List<AlarmFireEventEntity>

    @Query("SELECT * FROM alarm_fire_events ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<AlarmFireEventEntity>

    @Query("SELECT * FROM alarm_fire_events WHERE state = 'PLAYBACK_STARTED' AND updatedAt < :before")
    suspend fun ringingBefore(before: Long): List<AlarmFireEventEntity>

    @Query(
        "DELETE FROM alarm_fire_events WHERE eventKey NOT IN " +
            "(SELECT eventKey FROM alarm_fire_events ORDER BY updatedAt DESC LIMIT :keep)",
    )
    suspend fun prune(keep: Int)
}

@Dao
interface WellbeingDao {
    @Query("SELECT * FROM wellbeing ORDER BY date DESC")
    fun observeAll(): Flow<List<WellbeingEntity>>

    @Query("SELECT * FROM wellbeing WHERE date = :date")
    suspend fun get(date: String): WellbeingEntity?

    @Query("SELECT * FROM wellbeing WHERE date BETWEEN :from AND :to")
    suspend fun getBetween(from: String, to: String): List<WellbeingEntity>

    @Query("SELECT * FROM wellbeing ORDER BY date DESC")
    suspend fun getAll(): List<WellbeingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(wellbeing: WellbeingEntity)
}
