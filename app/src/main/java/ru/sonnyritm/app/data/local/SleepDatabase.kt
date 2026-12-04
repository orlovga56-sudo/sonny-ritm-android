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
    ],
    version = 2,
    exportSchema = true,
)
abstract class SleepDatabase : RoomDatabase() {
    abstract fun sleepDao(): SleepDao
    abstract fun alarmDao(): AlarmDao
    abstract fun wellbeingDao(): WellbeingDao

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
    }
}
