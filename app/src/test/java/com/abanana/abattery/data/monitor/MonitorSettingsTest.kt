package com.abanana.abattery.data.monitor

import org.junit.Assert.*
import org.junit.Test

class MonitorSettingsTest {
    @Test fun defaultsAndPriorityUseDecimalStorage() {
        val s = MonitorSettings.DEFAULT
        s.validate()
        assertEquals(15_000L, s.intervalMs(true, false))
        assertEquals(15_000L, s.intervalMs(true, true))
        assertEquals(30_000L, s.intervalMs(false, true))
        assertEquals(120_000L, s.intervalMs(false, false))
        assertEquals(100_000_000L, s.logLimitBytes)
        assertEquals(75_000_000L, s.logTargetBytes)
        assertFalse(s.chargeAlertEnabled)
        assertFalse(s.temperatureAlertEnabled)
    }
    @Test fun resetAndLongIntervalStalenessAreIndependent() {
        val s = MonitorSettings(chargeIntervalSec = 5, screenOnIntervalSec = 300,
            screenOffIntervalSec = 1800, logLimitMb = 12)
        assertEquals(3_660_000L, s.staleAfterMs(false, false))
        assertEquals(360_000L, MonitorSettings.DEFAULT.staleAfterMs(false, false))
        val reset = s.copy(screenOffIntervalSec = MonitorSettings.DEFAULT.screenOffIntervalSec)
        assertEquals(5, reset.chargeIntervalSec)
        assertEquals(300, reset.screenOnIntervalSec)
        assertEquals(12, reset.logLimitMb)
    }
    @Test fun invalidValuesAreRejected() {
        val invalid = listOf(MonitorSettings(chargeIntervalSec = 6), MonitorSettings(screenOffIntervalSec = 20),
            MonitorSettings(logLimitMb = 0), MonitorSettings(chargeAlertPercent = 101),
            MonitorSettings(lowTemperatureC = 45, highTemperatureC = 45))
        for (s in invalid) {
            try { s.validate(); fail("Accepted $s") } catch (_: IllegalArgumentException) { }
        }
    }
}
