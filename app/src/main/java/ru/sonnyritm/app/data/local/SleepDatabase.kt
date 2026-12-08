package ru.sonnyritm.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SleepNightEntity::class,
        SleepIntervalEntity::class,
        AlarmEntity::class,
        WellbeingEntity::class,
        BackupRestoreJournalEntity::class,
        AlarmFireEventEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
abstract class SleepDatabase : RoomDatabase() {
    abstract fun sleepDao(): SleepDao
    abstract fun alarmDao(): AlarmDao
    abstract fun wellbeingDao(): WellbeingDao
    abstract fun backupRestoreJournalDao(): BackupRestoreJournalDao
    abstract fun alarmFireEventDao(): AlarmFireEventDao

    companion object {
        /**
         * Vibration was removed from the product, so the unused `vibrate`
         * column is dropped while every other alarm field is preserved.
         * SQLite on minSdk 26 does not support DROP COLUMN, therefore the
         * table is recreated and the data is copied across.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `alarms_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`hour` INTEGER NOT NULL, " +
                        "`minute` INTEGER NOT NULL, " +
                        "`label` TEXT NOT NULL, " +
                        "`daysMask` INTEGER NOT NULL, " +
                        "`soundKey` TEXT NOT NULL, " +
                        "`volume` REAL NOT NULL, " +
                        "`gradual` INTEGER NOT NULL, " +
                        "`windowMinutes` INTEGER NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`repeatWeekly` INTEGER NOT NULL, " +
                        "`snoozeMinutes` INTEGER NOT NULL, " +
                        "`lastTriggered` INTEGER)"
                )
                db.execSQL(
                    "INSERT INTO `alarms_new` (" +
                        "`id`, `hour`, `minute`, `label`, `daysMask`, `soundKey`, " +
                        "`volume`, `gradual`, `windowMinutes`, `enabled`, " +
                        "`repeatWeekly`, `snoozeMinutes`, `lastTriggered`) " +
                        "SELECT `id`, `hour`, `minute`, `label`, `daysMask`, `soundKey`, " +
                        "`volume`, `gradual`, `windowMinutes`, `enabled`, " +
                        "`repeatWeekly`, `snoozeMinutes`, `lastTriggered` FROM `alarms`"
                )
                db.execSQL("DROP TABLE `alarms`")
                db.execSQL("ALTER TABLE `alarms_new` RENAME TO `alarms`")
            }
        }

        /**
         * Sleep stages and the manual-correction flag are additive, so the
         * existing rows are preserved untouched. Old records simply have no
         * stage data and are not marked as manually edited.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sleep_nights` ADD COLUMN `deepSleepMinutes` INTEGER")
                db.execSQL("ALTER TABLE `sleep_nights` ADD COLUMN `remSleepMinutes` INTEGER")
                db.execSQL("ALTER TABLE `sleep_nights` ADD COLUMN `lightSleepMinutes` INTEGER")
                db.execSQL("ALTER TABLE `sleep_nights` ADD COLUMN `manuallyEdited` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * A single-row journal is enough: only one restore can be in progress.
         * It stores the previous and target DataStore settings as versioned JSON,
         * so startup recovery can either roll the settings back or finish the
         * restore without touching sleep data.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `backup_restore_journal` (" +
                        "`id` INTEGER NOT NULL, " +
                        "`phase` TEXT NOT NULL, " +
                        "`previousSettings` TEXT NOT NULL, " +
                        "`targetSettings` TEXT NOT NULL, " +
                        "`startedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
            }
        }

        /**
         * Adds the schedule generation counter used to drop stale alarm events.
         * The column is additive with a default, so existing alarm rows keep their
         * state and start with generation 0 until the next reschedule.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `scheduleRevision` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * The per-alarm loudness switch is additive. Existing alarms keep their
         * volume and melody and start with the safe non-enhanced mode.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `louder` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Adds the built-in fallback melody used when the primary melody of an
         * alarm is unavailable (deleted user file, lost permission, ...). The
         * default keeps the historical behaviour: the bundled «Рассвет».
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `fallbackSoundKey` TEXT NOT NULL DEFAULT 'dawn_light'")
            }
        }

        /**
         * Durable alarm-fire journal. It only adds a table: every existing
         * alarm, night and setting is preserved untouched. Rows are created
         * from the next scheduled occurrence onwards.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `alarm_fire_events` (" +
                        "`eventKey` TEXT NOT NULL, " +
                        "`alarmId` INTEGER NOT NULL, " +
                        "`scheduleRevision` INTEGER NOT NULL, " +
                        "`triggerAt` INTEGER NOT NULL, " +
                        "`startFull` INTEGER NOT NULL, " +
                        "`state` TEXT NOT NULL, " +
                        "`attempts` INTEGER NOT NULL, " +
                        "`claimed` INTEGER NOT NULL, " +
                        "`lastError` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`eventKey`))"
                )
            }
        }

        val ALL = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
        )
    }
}
