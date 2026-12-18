package com.abanana.abattery.data.monitor

/** Shared persisted settings. MB is decimal storage, never RAM or MiB. */
data class MonitorSettings(
    val chargeIntervalSec: Int = 15,
    val screenOnIntervalSec: Int = 30,
    val screenOffIntervalSec: Int = 120,
    val logLimitMb: Int = 100,
    val chargeAlertEnabled: Boolean = false,
    val chargeAlertPercent: Int = 80,
    val temperatureAlertEnabled: Boolean = false,
    val lowTemperatureC: Int = 5,
    val highTemperatureC: Int = 45,
) {
    val logLimitBytes: Long get() = logLimitMb * 1_000_000L
    val logTargetBytes: Long get() = logLimitBytes * 3 / 4

    fun intervalMs(charging: Boolean, screenOn: Boolean): Long = 1000L * when {
        charging -> chargeIntervalSec
        screenOn -> screenOnIntervalSec
        else -> screenOffIntervalSec
    }

    fun validate() {
        require(chargeIntervalSec in 5..300 && chargeIntervalSec % 5 == 0)
        require(screenOnIntervalSec in 5..300 && screenOnIntervalSec % 5 == 0)
        require(screenOffIntervalSec in 30..1800 && screenOffIntervalSec % 30 == 0)
        require(logLimitMb in 1..10000)
        require(chargeAlertPercent in 1..100)
        require(lowTemperatureC in -40..100 && highTemperatureC in -40..100)
        require(lowTemperatureC < highTemperatureC)
    }

    /** Defaults retain the old six-minute grace; long targets get scheduling slack. */
    fun staleAfterMs(charging: Boolean, screenOn: Boolean): Long =
        maxOf(360_000L, intervalMs(charging, screenOn) * 2 + 60_000L)

    companion object { val DEFAULT = MonitorSettings() }
}
