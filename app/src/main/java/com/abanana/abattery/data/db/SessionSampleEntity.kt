package com.abanana.abattery.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "session_samples",
    indices = [Index("sessionId"), Index("ts"), Index(value=["sessionId","ts"])],
)
data class SessionSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val ts: Long,
    val soc: Int?,
    val chargeCounterUah: Long?,
    val currentUa: Int?,
    val voltageMv: Int?,
    val tempDeciC: Int?,
    val screenOn: Boolean,
)
