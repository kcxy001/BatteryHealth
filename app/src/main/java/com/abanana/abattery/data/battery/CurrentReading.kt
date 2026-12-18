package com.abanana.abattery.data.battery

import android.os.BatteryManager
import kotlin.math.abs

/** Shared by foreground and service readings, including a plug-edge blind window. */
object CurrentReading {
    private var lastPlugged: Int? = null
    private var blindUntilMs = 0L

    @Synchronized
    fun sanitize(rawUa: Int?, plugged: Int, status: Int, nowMs: Long): Int? =
        observe(rawUa, plugged, status, nowMs).value

    data class Observation(val value: Int?, val blindWindow: Boolean)

    @Synchronized
    fun observe(rawUa: Int?, plugged: Int, status: Int, nowMs: Long): Observation {
        if (lastPlugged != null && lastPlugged != plugged) blindUntilMs = nowMs + 20_000L
        lastPlugged = plugged
        if (nowMs < blindUntilMs) return Observation(null, true)
        return Observation(normalize(rawUa, status), false)
    }

    fun normalize(rawUa: Int?, status: Int): Int? {
        val value = rawUa?.takeIf { it != Int.MIN_VALUE && abs(it.toLong()) <= 30_000_000L } ?: return null
        return when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> abs(value)
            BatteryManager.BATTERY_STATUS_DISCHARGING -> -abs(value)
            else -> value
        }
    }
}
