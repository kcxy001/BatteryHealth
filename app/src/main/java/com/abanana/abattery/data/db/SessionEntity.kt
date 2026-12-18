package com.abanana.abattery.data.db

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey

/** Session headers and child tables are the persisted source for analysis. */
@Entity(
    tableName = "sessions",
    indices = [Index("startTs"), Index("type"), Index(value = ["uuid"], unique = true),
        Index(value = ["type", "profileId", "startTs", "id"]), Index(value = ["type", "startTs", "id"])],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    val startTs: Long,
    val endTs: Long?,
    val startSoc: Int?,
    val endSoc: Int?,
    val startCounterUah: Long?,
    val endCounterUah: Long?,
    val mahDelta: Int?,
    val deltaSoc: Int?,
    val avgTempDeciC: Float?,
    val screenOnRatio: Float?,
    val sampleCount: Int,
    val maxGapSec: Int,
    val interrupted: Boolean,
    // Accumulators refreshed on every sample so a killed process loses nothing.
    val sumTempDeciC: Long = 0L,
    val tempSamples: Int = 0,
    val screenOnMs: Long = 0L,
    val activeMs: Long = 0L,
    val lastSampleTs: Long = 0L,
    val weight: Float? = null,
    val capacityEstMah: Int? = null,
    // Immutable per-charge snapshot. Null for records predating this estimator.
    val healthDesignMah: Int? = null,
    val healthPercent: Float? = null,
    val healthEstimateVersion: Int? = null,
    val healthBackfilled: Boolean? = null,
    @ColumnInfo(defaultValue = "''") val uuid: String = java.util.UUID.randomUUID().toString(),
    @ColumnInfo(defaultValue = "'original'") val profileId: String = "original",
    @ColumnInfo(defaultValue = "0") val crossesProfileBoundary: Boolean = false,
) {
    companion object {
        const val TYPE_CHARGE = 0
        const val TYPE_DISCHARGE = 1
    }
}
