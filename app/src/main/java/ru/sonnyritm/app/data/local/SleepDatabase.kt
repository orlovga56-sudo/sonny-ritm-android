package ru.sonnyritm.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        SleepNightEntity::class,
        SleepIntervalEntity::class,
        AlarmEntity::class,
        WellbeingEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class SleepDatabase : RoomDatabase() {
    abstract fun sleepDao(): SleepDao
    abstract fun alarmDao(): AlarmDao
    abstract fun wellbeingDao(): WellbeingDao
}
