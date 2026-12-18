package com.abanana.abattery.data.monitor

import android.content.Intent
import android.view.FrameMetrics
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Window
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics
import com.abanana.abattery.presentation.main.MainActivity
import com.abanana.abattery.service.BatteryCollectionService
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in runtime measurement; writes only to the explicitly selected emulator's target app. */
@RunWith(AndroidJUnit4::class)
class RuntimePerformanceTest {
    @Test fun foregroundAndServiceShareCachedProbesForSeventySeconds() {
        assumeTrue("Pass -e capturePerformance true to run the 70-second measurement",
            InstrumentationRegistry.getArguments().getString("capturePerformance") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        require(android.os.Build.HARDWARE in setOf("ranchu", "goldfish")) {
            "Performance capture requires a dedicated emulator"
        }
        val previousSettings = MonitorPreferences.settings(context)
        val previousEnabled = MonitorPreferences.enabled(context)
        val frameThread = HandlerThread("ABatteryFrameMetrics").apply { start() }
        val frameDurations = mutableListOf<Long>()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            synchronized(frameDurations) { frameDurations += metrics.getMetric(FrameMetrics.TOTAL_DURATION) }
        }
        MonitorPreferences.saveSettings(context, previousSettings.copy(chargeIntervalSec = 5,
            screenOnIntervalSec = 5, screenOffIntervalSec = 30))
        MonitorPreferences.setEnabled(context, true)
        RuntimeDiagnostics.resetTimings()
        val started = SystemClock.elapsedRealtime()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity { it.window.addOnFrameMetricsAvailableListener(listener, Handler(frameThread.looper)) }
            SystemClock.sleep(70_000)
            val metrics = RuntimeDiagnostics.snapshot()
            val timingJson = JSONObject()
            for ((name, value) in metrics) timingJson.put(name, JSONObject()
                .put("count", value.count).put("totalMs", value.totalNs / 1_000_000.0)
                .put("meanMs", if (value.count == 0L) 0.0 else value.totalNs / 1_000_000.0 / value.count)
                .put("maxMs", value.maxNs / 1_000_000.0))
            val frames = synchronized(frameDurations) { frameDurations.toList() }
            val report = JSONObject().put("durationMs", SystemClock.elapsedRealtime() - started)
                .put("configuration", "foreground dashboard at 500ms plus foreground service at 5s; empty dedicated API36 emulator")
                .put("metrics", timingJson).put("frames", JSONObject().put("count", frames.size)
                    .put("meanMs", if (frames.isEmpty()) 0.0 else frames.average() / 1_000_000.0)
                    .put("maxMs", (frames.maxOrNull() ?: 0) / 1_000_000.0)
                    .put("over16_67ms", frames.count { it > 16_666_667 }))
            File(context.filesDir, "runtime-performance.json").writeText(report.toString(2))
            assertTrue("Foreground polling stopped", (metrics["ui.live_read"]?.count ?: 0) >= 100)
            assertTrue("Background sampling stopped", (metrics["sample.insert"]?.count ?: 0) >= 10)
            assertTrue("Dumpsys cache not shared", (metrics["battery.dumpsys"]?.count ?: 0) in 1L..2L)
            assertTrue("Metadata cache not reused", (metrics["battery.metadata"]?.count ?: 0) in 1L..2L)
            assertTrue("Design capacity cache not reused", (metrics["battery.design"]?.count ?: 0) in 1L..1L)
            assertTrue("No actual window frames captured", frames.isNotEmpty())
        } finally {
            scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
            scenario.close()
            frameThread.quitSafely()
            MonitorPreferences.saveSettings(context, previousSettings)
            MonitorPreferences.setEnabled(context, previousEnabled)
            context.stopService(Intent(context, BatteryCollectionService::class.java))
        }
    }
}
