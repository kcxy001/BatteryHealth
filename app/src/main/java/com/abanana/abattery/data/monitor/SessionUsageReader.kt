package com.abanana.abattery.data.monitor

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.abanana.abattery.data.db.SessionAppUsageEntity
import com.abanana.abattery.data.db.SessionEntity
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics

internal class SessionUsageReader(
    private val context: Context,
    private val systemAccess: MonitorSystemAccess,
) {
    // Read at session close before the system log expires; clamp OEM events to the session window.
    fun read(session: SessionEntity): List<SessionAppUsageEntity> {
        val end = session.endTs ?: return emptyList()
        if (!systemAccess.hasUsageAccess()) return emptyList()
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val durationMs = (end - session.startTs).coerceAtLeast(0L)
        val rows = mutableListOf<SessionAppUsageEntity>()
        val opened = HashMap<String, Long>()
        val event = UsageEvents.Event()
        try {
            val events = usm.queryEvents(session.startTs, end)
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> if (isUserAppUsage(pkg)) {
                        opened[pkg] = event.timeStamp
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED -> {
                        val start = opened.remove(pkg) ?: continue
                        val row = clampedUsageRow(session.id, pkg, start, event.timeStamp, session.startTs, durationMs)
                        if (row != null) rows += row
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            RuntimeDiagnostics.unavailable("sample.usage_events")
            return emptyList()
        }
        val closeAt = min(end, System.currentTimeMillis())
        for ((pkg, start) in opened) {
            val row = clampedUsageRow(session.id, pkg, start, closeAt, session.startTs, durationMs)
            if (row != null) rows += row
        }
        return mergeSamePackageOverlaps(rows)
    }

    // Split-screen events can overlap within one package; persist their union.
    private fun mergeSamePackageOverlaps(rows: List<SessionAppUsageEntity>): List<SessionAppUsageEntity> =
        rows.groupBy { it.packageName }.flatMap { (_, pkgRows) ->
            val merged = mutableListOf<SessionAppUsageEntity>()
            for (row in pkgRows.sortedBy { it.startOffsetMs }) {
                val last = merged.lastOrNull()
                if (last != null && row.startOffsetMs <= last.endOffsetMs) {
                    if (row.endOffsetMs > last.endOffsetMs) {
                        merged[merged.lastIndex] = last.copy(endOffsetMs = row.endOffsetMs)
                    }
                } else {
                    merged += row
                }
            }
            merged
        }.sortedBy { it.startOffsetMs }

    private fun isUserAppUsage(pkg: String): Boolean =
        pkg != context.packageName &&
            pkg != "android" &&
            pkg != "com.android.systemui"

    private fun clampedUsageRow(
        sessionId: Long,
        pkg: String,
        rawStart: Long,
        rawEnd: Long,
        sessionStart: Long,
        durationMs: Long,
    ): SessionAppUsageEntity? {
        val start = rawStart.coerceAtLeast(sessionStart) - sessionStart
        val end = rawEnd.coerceIn(sessionStart, sessionStart + durationMs) - sessionStart
        if (end - start < MIN_APP_SEGMENT_MS) return null
        return SessionAppUsageEntity(
            sessionId = sessionId,
            packageName = pkg,
            startOffsetMs = start,
            endOffsetMs = end,
        )
    }

    private companion object {
        const val MIN_APP_SEGMENT_MS = 10_000L
    }
}
