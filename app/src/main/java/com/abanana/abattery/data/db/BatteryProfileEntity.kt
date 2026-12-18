package com.abanana.abattery.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "battery_profiles")
data class BatteryProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val effectiveFromMs: Long,
    val effectiveToMs: Long? = null,
    val designCapacityMah: Int? = null,
    val capacitySource: String = "unknown",
    val notes: String = "",
    val createdAtMs: Long,
    val archived: Boolean = false,
)

/** Only this Room row owns the active battery identity. */
@Entity(tableName = "battery_profile_state")
data class BatteryProfileStateEntity(@PrimaryKey val id: Int = 1, val activeProfileId: String)
