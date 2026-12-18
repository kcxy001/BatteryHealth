package com.abanana.abattery.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Foreground app interval inside a session, backfilled from UsageStatsManager on close. */
@Entity(
    tableName = "session_app_usage",
    indices = [Index("sessionId"), Index(value=["sessionId","packageName","startOffsetMs"])],
)
data class SessionAppUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val packageName: String,
    val startOffsetMs: Long,
    val endOffsetMs: Long,
)
