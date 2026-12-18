package com.abanana.abattery.data.battery

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import kotlinx.coroutines.CancellationException
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics

internal object BatteryReadings {
    fun stickyBatteryIntent(context: Context): Intent? {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(null, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(null, filter)
        }
    }

    data class CurrentObservation(val value: Int?, val failed: Boolean = false)

    fun currentUa(manager: BatteryManager?): Int? = currentObservation(manager).value

    fun currentObservation(manager: BatteryManager?): CurrentObservation {
        if (manager == null) return CurrentObservation(null)
        return try {
            CurrentObservation(manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != Int.MIN_VALUE })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            RuntimeDiagnostics.failure("battery.current", error)
            CurrentObservation(null, failed = true)
        }
    }

    // Keep exceptions visible here: the sampler and OEM metadata probes have different fallback policies.
    fun chargeCounterUah(manager: BatteryManager): Long {
        val value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        } else {
            manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).toLong()
        }
        return value.takeIf { it > 0 } ?: -1L
    }
}
