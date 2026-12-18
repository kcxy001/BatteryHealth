package com.abanana.abattery.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Qualification is separate from immutable historical health snapshots. */
@Entity(tableName = "session_quality")
data class SessionQualityEntity(
    @PrimaryKey val sessionId: Long,
    val version: Int,
    val eligible: Boolean,
    val reasonCodes: String,
    val evidence: String,
    val evaluatedAtMs: Long,
    val sampleCount: Int,
    val coverageRatio: Float,
)
