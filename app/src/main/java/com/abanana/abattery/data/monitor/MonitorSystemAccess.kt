package com.abanana.abattery.data.monitor

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.abanana.abattery.service.BatteryCollectionService

internal interface MonitorSystemAccess {
    fun hasUsageAccess(): Boolean
    fun usageAccessIntent(): Intent
    fun startService()
    fun stopService()
    fun hidePersistentNotification(): Boolean
    fun setHidePersistentNotification(hide: Boolean, running: Boolean)
    fun notificationChannelSettingsIntent(): Intent
    fun isIgnoringBatteryOptimizations(): Boolean
    fun ignoreBatteryOptimizationsIntent(): Intent
}

internal class AndroidMonitorSystemAccess(private val context: Context) : MonitorSystemAccess {
    override fun hasUsageAccess(): Boolean = try {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) {
        false
    }

    override fun usageAccessIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    override fun startService() {
        MonitorPreferences.setEnabled(context, true)
        ContextCompat.startForegroundService(
            context,
            Intent(context, BatteryCollectionService::class.java),
        )
    }

    override fun stopService() {
        MonitorPreferences.setEnabled(context, false)
        context.stopService(Intent(context, BatteryCollectionService::class.java))
    }

    override fun hidePersistentNotification(): Boolean =
        MonitorPreferences.hidePersistentNotification(context)

    override fun setHidePersistentNotification(hide: Boolean, running: Boolean) {
        MonitorPreferences.setHidePersistentNotification(context, hide)
        if (running) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, BatteryCollectionService::class.java)
                    .setAction(BatteryCollectionService.ACTION_REFRESH_NOTIFICATION),
            )
        }
    }

    override fun notificationChannelSettingsIntent(): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, BatteryCollectionService.CHANNEL_ID)
        }

    override fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    override fun ignoreBatteryOptimizationsIntent(): Intent =
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )
}
