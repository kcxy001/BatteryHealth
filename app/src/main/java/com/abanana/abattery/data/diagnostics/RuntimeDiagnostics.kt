package com.abanana.abattery.data.diagnostics

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log

internal object RuntimeDiagnostics {
    private val recorder = DiagnosticRecorder(SystemClock::elapsedRealtime) { kind, message ->
        if (kind == "error") Log.w("ABatteryDiagnostics", message)
        else Log.i("ABatteryDiagnostics", message)
    }
    @Volatile private var timingsEnabled = false

    fun configure(context: Context) {
        timingsEnabled = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    fun unavailable(operation: String) = recorder.report(operation)
    fun failure(operation: String, error: Exception) = recorder.report(operation, error)
    fun snapshot() = recorder.snapshot()
    fun resetTimings() = recorder.resetTimings()
    fun record(operation: String, elapsedNs: Long) {
        if (timingsEnabled) recorder.timing(operation, elapsedNs)
    }

    fun <T> measure(operation: String, block: () -> T): T {
        if (!timingsEnabled) return block()
        val started = SystemClock.elapsedRealtimeNanos()
        try { return block() }
        finally { recorder.timing(operation, SystemClock.elapsedRealtimeNanos() - started) }
    }

    suspend fun <T> measureSuspending(operation: String, block: suspend () -> T): T {
        if (!timingsEnabled) return block()
        val started = SystemClock.elapsedRealtimeNanos()
        try { return block() }
        finally { recorder.timing(operation, SystemClock.elapsedRealtimeNanos() - started) }
    }
}
