package com.abanana.abattery.presentation.history

import android.content.Intent
import android.accessibilityservice.AccessibilityServiceInfo
import android.database.sqlite.SQLiteDatabase
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.os.ParcelFileDescriptor
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Opt-in end-to-end probe against the emulator's existing isolated QA database. */
@RunWith(AndroidJUnit4::class)
class HistoryFeedbackProbeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation
    private val samples = JSONArray()
    private val checks = JSONObject()
    private val dates = Regex("\\d{2}-\\d{2} \\d{2}:\\d{2}")
    private var jumpAt = 0L

    private fun nodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo) {
            result += node
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        automation.rootInActiveWindow?.let(::visit)
        return result
    }

    private fun snapshot(phase: String): List<String> {
        val text = nodes().flatMap { listOfNotNull(it.text?.toString()?.takeIf(String::isNotEmpty),
            it.contentDescription?.toString()?.takeIf(String::isNotEmpty)) }.toMutableList()
        for (feedback in feedbackTexts()) if (feedback !in text) text += feedback
        samples.put(JSONObject().put("phase", phase).put("elapsed_ms", SystemClock.elapsedRealtime() - jumpAt)
            .put("texts", JSONArray(text)).put("feedback", text.firstOrNull { it.startsWith("已定位到") } ?: JSONObject.NULL))
        return text
    }

    // Read the real semantics tree without a Compose test rule: its virtual clock
    // would change LaunchedEffect delays and invalidate a wall-clock expiry probe.
    private fun feedbackTexts(): List<String> {
        val result = mutableListOf<String>()
        instrumentation.runOnMainSync {
            fun visitNode(node: SemanticsNode) {
                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.forEach {
                    if (it.text.startsWith("已定位到") && !node.boundsInWindow.isEmpty) result += it.text
                }
                node.children.forEach(::visitNode)
            }
            fun visitView(view: View) {
                if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") {
                    val owner = view.javaClass.getMethod("getSemanticsOwner").invoke(view) as SemanticsOwner
                    visitNode(owner.unmergedRootSemanticsNode)
                }
                if (view is ViewGroup) for (i in 0 until view.childCount) visitView(view.getChildAt(i))
            }
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .forEach { visitView(it.window.decorView) }
        }
        return result
    }

    private fun awaitText(label: String, timeout: Long = 10000): AccessibilityNodeInfo {
        val until = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < until) {
            nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }?.let { return it }
            SystemClock.sleep(100)
        }
        error("UI target not found: $label")
    }

    private fun tap(x: Float, y: Float) {
        val at = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(at, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            check(automation.injectInputEvent(event, true))
            event.recycle()
            if (action == MotionEvent.ACTION_DOWN) SystemClock.sleep(60)
        }
    }

    private fun click(label: String) {
        val bounds = Rect()
        awaitText(label).getBoundsInScreen(bounds)
        tap(bounds.exactCenterX(), bounds.exactCenterY())
        SystemClock.sleep(100)
    }

    private fun historyCardAction(): AccessibilityNodeInfo? {
        val card = nodes().firstOrNull { it.viewIdResourceName?.endsWith("adaptive-card-history") == true } ?: return null
        fun action(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.text?.toString() == "查看全部") return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { child ->
                action(child)?.let { return it }
            }
            return null
        }
        return action(card)
    }

    private fun locate(phase: String): List<String> {
        val bounds = Rect()
        awaitText("日期滑条").getBoundsInScreen(bounds)
        SystemClock.sleep(250)
        checks.put("slider_bounds", bounds.toShortString())
        jumpAt = SystemClock.elapsedRealtime()
        tap(bounds.exactCenterX(), (bounds.bottom - 2).toFloat())
        val until = SystemClock.elapsedRealtime() + 2000
        while (SystemClock.elapsedRealtime() < until) {
            val text = snapshot(phase)
            if (text.any { it.startsWith("已定位到") }) return text
            SystemClock.sleep(250)
        }
        instrumentation.sendStatus(0, Bundle().apply {
            putString("stream", "HISTORY_FEEDBACK_JSON:${JSONObject().put("checks", checks).put("samples", samples)}\n")
        })
        shot("locate-feedback-visible")
        error("No locate feedback captured within two seconds")
    }

    private fun sampleUntil(phase: String, elapsed: Long): List<String> {
        var text: List<String>
        do {
            val at = SystemClock.elapsedRealtime()
            text = snapshot(phase)
            val remaining = jumpAt + elapsed - SystemClock.elapsedRealtime()
            if (remaining <= 0) return text
            SystemClock.sleep(minOf(remaining, (250 - (SystemClock.elapsedRealtime() - at)).coerceAtLeast(1)))
        } while (true)
    }

    private fun shot(name: String) {
        val bitmap = automation.takeScreenshot() ?: error("Screenshot unavailable")
        val runId = InstrumentationRegistry.getArguments().getString("historyFeedbackRunId") ?: "manual"
        require(runId.matches(Regex("[a-zA-Z0-9-]+")))
        val folder = File(instrumentation.targetContext.filesDir, "history-feedback-probe/$runId").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun feedbackExpiresAcrossTabsAndDetailWithoutReplaying() {
        assumeTrue("Opt in with instrumentation argument historyFeedbackProbe=true",
            InstrumentationRegistry.getArguments().getString("historyFeedbackProbe") == "true")
        check(Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk")) { "History QA probe is emulator-only" }
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 0
        }
        val intent = instrumentation.targetContext.packageManager
            .getLaunchIntentForPackage(instrumentation.targetContext.packageName)!!
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        instrumentation.targetContext.startActivity(intent)
        awaitText("电池健康")
        // Metrics and history share this label; locate the owning card before opening it.
        var historyAction: AccessibilityNodeInfo? = null
        repeat(20) {
            if (historyAction == null) {
                historyAction = historyCardAction()
                if (historyAction == null) {
                    nodes().firstOrNull { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    SystemClock.sleep(250)
                }
            }
        }
        SystemClock.sleep(600)
        var target = historyCardAction() ?: error("History card action not found")
        while (!target.isClickable && target.parent != null) target = target.parent
        val targetBounds = Rect().also(target::getBoundsInScreen)
        checks.put("history_entry_bounds", targetBounds.toShortString())
        checks.put("history_entry_click", target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(500)
        snapshot("history-entry")
        shot("history-entry")

        val earliest = SQLiteDatabase.openDatabase(instrumentation.targetContext.getDatabasePath("abattery.db").path,
            null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT startTs FROM sessions WHERE endTs IS NOT NULL AND type=0 ORDER BY startTs,id LIMIT 1", null).use { cursor ->
                check(cursor.moveToFirst()); cursor.getLong(0)
            }
        }
        val targetTime = SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(Date(earliest))
        locate("unalignable")
        SystemClock.sleep(250)
        val first = snapshot("unalignable-settled")
        val feedback = first.first { it.startsWith("已定位到") }
        val actualDate = feedback.removePrefix("已定位到")
        val visibleDates = first.filter { dates.matches(it) }
        checks.put("feedback_text", feedback).put("visible_rows", JSONArray(visibleDates))
        checks.put("target_time", targetTime)
        checks.put("target_is_visible", targetTime in visibleDates && actualDate.takeLast(5) == targetTime.take(5))
        val listNode = nodes().firstOrNull { it.viewIdResourceName?.endsWith("history-list") == true }
            ?: error("History list bounds unavailable")
        val listBounds = Rect().also(listNode::getBoundsInScreen)
        var targetCard = nodes().firstOrNull { it.text?.toString() == targetTime }
            ?: error("Located row is not visible")
        while (!targetCard.isClickable && targetCard.parent != null) targetCard = targetCard.parent
        val cardBounds = Rect().also(targetCard::getBoundsInScreen)
        checks.put("target_card_bounds", cardBounds.toShortString()).put("list_bounds", listBounds.toShortString())
        checks.put("target_cannot_top_align", cardBounds.top > listBounds.top + 2)
        shot("locate-feedback-visible")
        val after = sampleUntil("expiry", 3500)
        checks.put("feedback_expires", after.none { it.startsWith("已定位到") })

        locate("tab-away")
        click("放电记录")
        sampleUntil("tab-away", 3500)
        click("充电记录")
        checks.put("expired_tab_feedback_not_replayed", snapshot("tab-return").none { it.startsWith("已定位到") })
        sampleUntil("tab-return", 4500)
        shot("tab-return")
        SystemClock.sleep(3000)

        locate("quick-tab")
        sampleUntil("quick-tab", 500)
        click("放电记录")
        click("充电记录")
        checks.put("quick_tab_return_does_not_extend_deadline", sampleUntil("quick-tab-return", 3500).none { it.startsWith("已定位到") })
        SystemClock.sleep(3000)

        val beforeDetail = locate("detail-away")
        click(beforeDetail.first { dates.matches(it) })
        awaitText("会话详情")
        sampleUntil("detail-away", 3500)
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input keyevent 4")).use { it.readBytes() }
        awaitText("充电记录")
        checks.put("expired_detail_feedback_not_replayed", snapshot("detail-return").none { it.startsWith("已定位到") })
        shot("detail-return")
        SystemClock.sleep(3500)

        checks.put("repeat_same_date_shows_new_feedback", locate("repeat-jump").any { it.startsWith("已定位到") })
        sampleUntil("repeat-jump", 3500)
        click("放电记录")
        locate("discharge")
        click("充电记录")
        sampleUntil("discharge-away", 3500)
        click("放电记录")
        checks.put("discharge_feedback_not_replayed", snapshot("discharge-return").none { it.startsWith("已定位到") })

        for (key in listOf("target_is_visible", "target_cannot_top_align", "feedback_expires",
            "expired_tab_feedback_not_replayed", "quick_tab_return_does_not_extend_deadline",
            "expired_detail_feedback_not_replayed", "repeat_same_date_shows_new_feedback", "discharge_feedback_not_replayed")) {
            assertTrue("Failed feedback check: $key", checks.getBoolean(key))
        }
    }

    @After fun report() {
        if (InstrumentationRegistry.getArguments().getString("historyFeedbackProbe") != "true") return
        val result = JSONObject().put("checks", checks).put("sample_interval_ms", 250).put("samples", samples)
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", "HISTORY_FEEDBACK_JSON:$result\n") })
    }
}
