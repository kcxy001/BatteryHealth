package com.abanana.abattery.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.abanana.abattery.R
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.presentation.main.MainActivity

/** Consumes existing battery events/readings, never writes samples or starts collection. */
class BatteryAlertController(private val context: Context) {
    private val prefs = context.getSharedPreferences("battery_alert_state", Context.MODE_PRIVATE)

    @Synchronized
    fun evaluate(battery: Intent?, chargeSessionKey: Long? = null) {
        if (battery == null || !MonitorPreferences.enabled(context)) return
        val settings = MonitorPreferences.settings(context)
        val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val soc = if (scale > 0 && level in 0..scale) level * 100 / scale else null
        val temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            .takeIf { it in -400..1000 }?.div(10f)
        val old = BatteryAlertStateMachine.State(
            charging = prefs.getBoolean("charging", false),
            chargeNotified = prefs.getBoolean("charge_notified", false),
            highLatched = prefs.getBoolean("high_latched", false),
            lowLatched = prefs.getBoolean("low_latched", false),
            chargeConfig = prefs.getString("charge_config", "") ?: "",
            temperatureConfig = prefs.getString("temperature_config", "") ?: "",
            chargeSessionKey = prefs.getLong("charge_session_key", -1L).takeIf { it >= 0 },
        )
        val evaluation = BatteryAlertStateMachine.evaluate(old, settings, plugged, soc, temp, chargeSessionKey)
        // Persist before notifying. Denied permission cannot produce a retry storm.
        val s = evaluation.state
        prefs.edit().putBoolean("charging", s.charging).putBoolean("charge_notified", s.chargeNotified)
            .putBoolean("high_latched", s.highLatched).putBoolean("low_latched", s.lowLatched)
            .putString("charge_config", s.chargeConfig).putString("temperature_config", s.temperatureConfig)
            .putLong("charge_session_key", s.chargeSessionKey ?: -1L).apply()
        ensureChannel(context)
        if (!notificationsAvailable(context)) return
        for (kind in evaluation.alerts) {
            val title = when (kind) {
                BatteryAlertStateMachine.Kind.CHARGE -> R.string.alert_charge_title
                BatteryAlertStateMachine.Kind.HIGH_TEMPERATURE -> R.string.alert_high_temperature_title
                BatteryAlertStateMachine.Kind.LOW_TEMPERATURE -> R.string.alert_low_temperature_title
            }
            val text = when (kind) {
                BatteryAlertStateMachine.Kind.CHARGE -> context.getString(R.string.alert_charge_text, soc, settings.chargeAlertPercent)
                BatteryAlertStateMachine.Kind.HIGH_TEMPERATURE -> context.getString(R.string.alert_temperature_text, temp, settings.highTemperatureC.toFloat())
                BatteryAlertStateMachine.Kind.LOW_TEMPERATURE -> context.getString(R.string.alert_temperature_text, temp, settings.lowTemperatureC.toFloat())
            }
            val tap = PendingIntent.getActivity(context, 200 + kind.ordinal,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_OPEN_MONITOR_SETTINGS, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle(context.getString(title))
                .setContentText(text).setContentIntent(tap).setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT).build()
            try { NotificationManagerCompat.from(context).notify(2000 + kind.ordinal, notification) }
            catch (_: SecurityException) { /* Permission may change between check and delivery. */ }
        }
    }

    companion object {
        const val CHANNEL_ID = "battery_alerts"
        const val EXTRA_OPEN_MONITOR_SETTINGS = "open_monitor_settings"
        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL_ID,
                    context.getString(R.string.alert_channel_name), NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
        fun notificationsAvailable(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                    Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            return context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL_ID)
                ?.importance != NotificationManager.IMPORTANCE_NONE
        }
        fun channelSettingsIntent(context: Context): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
    }
}
