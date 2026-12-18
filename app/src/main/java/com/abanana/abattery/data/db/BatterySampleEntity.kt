package com.abanana.abattery.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One periodic or event-driven battery reading; null means the field was not reported. */
@Entity(
    tableName = "battery_samples",
    indices = [Index("timestampMs")],
)
data class BatterySampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val soc: Int?,
    val chargeCounterUah: Long?,
    val currentUa: Int?,
    val voltageMv: Int?,
    val tempDeciC: Int?,
    val chargeStatus: Int,
    val plugged: Int,
    val screenOn: Boolean,
)
