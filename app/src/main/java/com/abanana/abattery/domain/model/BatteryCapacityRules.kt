package com.abanana.abattery.domain.model

/** Plausible battery capacities; current/rate limits and import compatibility have separate rules. */
object BatteryCapacityRules {
    const val MIN_MAH = 500
    const val MAX_MAH = 30_000
    const val UAH_PER_MAH = 1_000L
    val MAH_RANGE = MIN_MAH..MAX_MAH
    val MAH_RANGE_DOUBLE = MIN_MAH.toDouble()..MAX_MAH.toDouble()
}
