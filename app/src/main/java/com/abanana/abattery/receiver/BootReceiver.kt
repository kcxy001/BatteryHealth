package com.abanana.abattery.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.abanana.abattery.service.BatteryCollectionService
import com.abanana.abattery.data.monitor.MonitorPreferences

/** Restarts the collector after reboot and after the package is updated. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (MonitorPreferences.enabled(context) &&
            (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED)) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, BatteryCollectionService::class.java),
            )
        }
    }
}
