package com.abanana.abattery.domain.model

enum class ChartRange(val durationMs: Long) {
    MINUTE(60_000L), TEN_MINUTES(600_000L), HOUR(3_600_000L), TWELVE_HOURS(43_200_000L);
    companion object {
        fun fromName(name: String?, fallback: ChartRange) = entries.firstOrNull { it.name == name } ?: fallback
    }
}

/** Null readings and long gaps break a line instead of fabricating zeroes. */
data class TimePoint(val ts: Long, val value: Float?, val gapLimitMs: Long = 150_000L)

data class HealthPoint(
    val sessionId: Long,
    val ts: Long,
    val percent: Float,
    val capacityMah: Int,
    val designMah: Int,
    val weight: Float,
    val backfilled: Boolean,
)
