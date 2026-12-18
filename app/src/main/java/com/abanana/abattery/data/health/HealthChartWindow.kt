package com.abanana.abattery.data.health

object HealthChartWindow {
    const val DAY_MS = 86_400_000L
    const val DEFAULT_DAYS = 90
    const val ALL = 0
    fun valid(days: Int) = days in 0..365
    fun displayStart(nowMs: Long, days: Int): Long {
        require(valid(days))
        return if (days == ALL) Long.MIN_VALUE else nowMs - days * DAY_MS
    }
    fun queryStart(nowMs: Long, days: Int, fitDays: Int): Long =
        if (days == ALL) Long.MIN_VALUE else displayStart(nowMs, days) - fitDays.coerceIn(0, 30) * DAY_MS / 2
}
