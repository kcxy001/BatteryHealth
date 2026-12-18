package com.abanana.abattery.service

import com.abanana.abattery.data.monitor.MonitorSettings

/** Persisted latches survive service/process recreation; no polling is introduced. */
object BatteryAlertStateMachine {
    const val TEMPERATURE_HYSTERESIS_C = 1f
    enum class Kind { CHARGE, HIGH_TEMPERATURE, LOW_TEMPERATURE }
    data class State(
        val charging: Boolean = false,
        val chargeNotified: Boolean = false,
        val highLatched: Boolean = false,
        val lowLatched: Boolean = false,
        val chargeConfig: String = "",
        val temperatureConfig: String = "",
        val chargeSessionKey: Long? = null,
    )
    data class Evaluation(val state: State, val alerts: List<Kind>)

    fun evaluate(previous: State, settings: MonitorSettings, charging: Boolean,
                 soc: Int?, temperatureC: Float?, chargeSessionKey: Long? = null): Evaluation {
        val chargeConfig = "${settings.chargeAlertEnabled}:${settings.chargeAlertPercent}"
        val tempConfig = "${settings.temperatureAlertEnabled}:${settings.lowTemperatureC}:${settings.highTemperatureC}"
        var s = previous.copy(charging = charging, chargeConfig = chargeConfig, temperatureConfig = tempConfig,
            chargeSessionKey = if (charging) chargeSessionKey ?: previous.chargeSessionKey else null)
        if (!charging || !previous.charging || previous.chargeConfig != chargeConfig || !settings.chargeAlertEnabled ||
            (chargeSessionKey != null && previous.chargeSessionKey != null && chargeSessionKey != previous.chargeSessionKey)) {
            s = s.copy(chargeNotified = false)
        }
        if (previous.temperatureConfig != tempConfig || !settings.temperatureAlertEnabled) {
            s = s.copy(highLatched = false, lowLatched = false)
        }
        val alerts = mutableListOf<Kind>()
        if (settings.chargeAlertEnabled && charging && soc != null && soc in 0..100 &&
            soc >= settings.chargeAlertPercent && !s.chargeNotified) {
            alerts += Kind.CHARGE
            s = s.copy(chargeNotified = true)
        }
        if (settings.temperatureAlertEnabled && temperatureC != null && temperatureC.isFinite() &&
            temperatureC in -40f..100f) {
            if (temperatureC <= settings.highTemperatureC - TEMPERATURE_HYSTERESIS_C) s = s.copy(highLatched = false)
            if (temperatureC >= settings.lowTemperatureC + TEMPERATURE_HYSTERESIS_C) s = s.copy(lowLatched = false)
            if (temperatureC > settings.highTemperatureC && !s.highLatched) {
                alerts += Kind.HIGH_TEMPERATURE
                s = s.copy(highLatched = true)
            }
            if (temperatureC < settings.lowTemperatureC && !s.lowLatched) {
                alerts += Kind.LOW_TEMPERATURE
                s = s.copy(lowLatched = true)
            }
        }
        return Evaluation(s, alerts)
    }
}
