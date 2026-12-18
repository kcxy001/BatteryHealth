package com.abanana.abattery.data.monitor

import androidx.test.platform.app.InstrumentationRegistry
import android.content.ContextWrapper
import com.abanana.abattery.data.db.IsolatedTestContext
import org.junit.Assert.*
import org.junit.Test

class MonitorSettingsPersistenceTest {
    @Test fun independentSettingsSurviveNewContextAndPreserveStopAndNotificationPreference() {
        // Instrumentation has the target UID; use an isolated preference namespace.
        val context = IsolatedTestContext()
        try {
        val prefs = context.getSharedPreferences("monitor_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        MonitorPreferences.setEnabled(context, false)
        prefs.edit().putBoolean("hide_persistent_notification", true).commit()
        val edited = MonitorSettings(chargeIntervalSec=5, screenOnIntervalSec=300,
            screenOffIntervalSec=1800, logLimitMb=147, chargeAlertEnabled=true, chargeAlertPercent=91,
            temperatureAlertEnabled=true, lowTemperatureC=7, highTemperatureC=47)
        MonitorPreferences.saveSettings(context, edited)
        assertTrue(prefs.edit().commit())
        val rebuilt = ContextWrapper(context)
        assertEquals(edited, MonitorPreferences.settings(rebuilt))
        assertFalse(MonitorPreferences.enabled(rebuilt))
        assertTrue(rebuilt.getSharedPreferences("monitor_prefs",0).getBoolean("hide_persistent_notification",false))
        MonitorPreferences.saveSettings(rebuilt, edited.copy(chargeIntervalSec=MonitorSettings.DEFAULT.chargeIntervalSec))
        assertEquals(300, MonitorPreferences.settings(context).screenOnIntervalSec)
        assertEquals(1800, MonitorPreferences.settings(context).screenOffIntervalSec)
        assertEquals(147, MonitorPreferences.settings(context).logLimitMb)
        assertFalse(MonitorPreferences.enabled(context))
        prefs.edit().clear().commit()
        } finally { context.cleanUp() }
    }
}
