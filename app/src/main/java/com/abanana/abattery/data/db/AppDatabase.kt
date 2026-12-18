package com.abanana.abattery.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        BatterySampleEntity::class,
        SessionEntity::class,
        SessionSampleEntity::class,
        SessionAppUsageEntity::class,
        BatteryProfileEntity::class,
        BatteryProfileStateEntity::class,
        SessionQualityEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun batteryDao(): BatteryDao

    companion object {
        const val NAME = "abattery.db"
        // Raw samples are only a staging buffer; session archives are the analysis source.
        const val BUFFER_RETENTION_MS = 3L * 24 * 60 * 60 * 1000
        const val SESSION_RETENTION_MS = 365L * 24 * 60 * 60 * 1000
    }
}
