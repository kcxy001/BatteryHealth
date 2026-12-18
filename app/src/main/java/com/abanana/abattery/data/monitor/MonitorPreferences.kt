package com.abanana.abattery.data.monitor

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

object MonitorPreferences {
    private const val HIDE_NOTIFICATION = "hide_persistent_notification"
    private const val ENABLED = "collection_enabled"
    fun enabled(context: Context): Boolean = prefs(context).getBoolean(ENABLED, true)
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(ENABLED, enabled).apply()
    }
    fun settings(context: Context): MonitorSettings {
        val p = prefs(context)
        val d = MonitorSettings.DEFAULT
        return MonitorSettings(
            chargeIntervalSec = p.getInt("charge_interval_sec", d.chargeIntervalSec),
            screenOnIntervalSec = p.getInt("screen_on_interval_sec", d.screenOnIntervalSec),
            screenOffIntervalSec = p.getInt("screen_off_interval_sec", d.screenOffIntervalSec),
            logLimitMb = p.getInt("log_limit_mb", d.logLimitMb),
            chargeAlertEnabled = p.getBoolean("charge_alert_enabled", d.chargeAlertEnabled),
            chargeAlertPercent = p.getInt("charge_alert_percent", d.chargeAlertPercent),
            temperatureAlertEnabled = p.getBoolean("temperature_alert_enabled", d.temperatureAlertEnabled),
            lowTemperatureC = p.getInt("low_temperature_c", d.lowTemperatureC),
            highTemperatureC = p.getInt("high_temperature_c", d.highTemperatureC),
        )
    }

    fun saveSettings(context: Context, settings: MonitorSettings) {
        settings.validate()
        val changed = settings != MonitorPreferences.settings(context)
        prefs(context).edit()
            .also { if (changed) it.putLong("settings_changed_at_ms", System.currentTimeMillis()) }
            .putInt("charge_interval_sec", settings.chargeIntervalSec)
            .putInt("screen_on_interval_sec", settings.screenOnIntervalSec)
            .putInt("screen_off_interval_sec", settings.screenOffIntervalSec)
            .putInt("log_limit_mb", settings.logLimitMb)
            .putBoolean("charge_alert_enabled", settings.chargeAlertEnabled)
            .putInt("charge_alert_percent", settings.chargeAlertPercent)
            .putBoolean("temperature_alert_enabled", settings.temperatureAlertEnabled)
            .putInt("low_temperature_c", settings.lowTemperatureC)
            .putInt("high_temperature_c", settings.highTemperatureC)
            .apply()
    }

    fun observeSettings(context: Context): Flow<MonitorSettings> = callbackFlow {
        val preferences = prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(settings(context))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(settings(context))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun settingsChangedAt(context: Context): Long? = prefs(context).getLong("settings_changed_at_ms", 0L).takeIf { it > 0 }

    fun observeEnabled(context: Context): Flow<Boolean> = callbackFlow {
        val preferences = prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == ENABLED) trySend(enabled(context))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(enabled(context))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    internal fun hidePersistentNotification(context: Context): Boolean =
        prefs(context).getBoolean(HIDE_NOTIFICATION, false)

    internal fun setHidePersistentNotification(context: Context, hide: Boolean) {
        prefs(context).edit().putBoolean(HIDE_NOTIFICATION, hide).apply()
    }

    internal fun chartPreference(context: Context, key: String, fallback: String): String =
        prefs(context).getString(key, fallback) ?: fallback

    internal fun saveChartPreference(context: Context, key: String, value: String) {
        prefs(context).edit().putString(key, value).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("monitor_prefs", Context.MODE_PRIVATE)
}
