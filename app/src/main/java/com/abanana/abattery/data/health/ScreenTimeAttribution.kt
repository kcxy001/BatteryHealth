package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionAppUsageEntity
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import java.util.TreeMap

/** Foreground time restricted to sampled screen-on periods, shared across simultaneous apps. */
internal object ScreenTimeAttribution {
    const val MAX_TRACKED_GAP_MS = 10L * 60 * 1000
    data class ForegroundInterval(val startOffsetMs: Long, val endOffsetMs: Long, val packages: List<String>)

    fun foregroundMs(
        session: SessionEntity,
        samples: List<SessionSampleEntity>,
        usages: List<SessionAppUsageEntity>,
    ): Map<String, Long> {
        val totals = mutableMapOf<String, Long>()
        for (interval in foregroundIntervals(session, samples, usages)) {
            val elapsed = interval.endOffsetMs - interval.startOffsetMs
            val share = elapsed / interval.packages.size
            val remainder = elapsed % interval.packages.size
            interval.packages.forEachIndexed { index, app ->
                totals[app] = (totals[app] ?: 0L) + share + if (index < remainder) 1L else 0L
            }
        }
        return totals.filterValues { it > 0 }
    }

    /** Merged foreground ranges for intersecting measurements without duplicating split-screen time. */
    fun foregroundIntervals(
        session: SessionEntity,
        samples: List<SessionSampleEntity>,
        usages: List<SessionAppUsageEntity>,
    ): List<ForegroundInterval> {
        val duration = ((session.endTs ?: session.lastSampleTs) - session.startTs).coerceAtLeast(0L)
        data class Event(val app: String?, val change: Int)
        val events = TreeMap<Long, MutableList<Event>>()
        fun interval(start: Long, end: Long, app: String?) {
            val a = start.coerceIn(0L, duration)
            val b = end.coerceIn(0L, duration)
            if (b <= a) return
            events.getOrPut(a) { mutableListOf() } += Event(app, 1)
            events.getOrPut(b) { mutableListOf() } += Event(app, -1)
        }
        // The collector attributes each bounded gap to the ending sample's screen state.
        var previous = 0L
        for (sample in samples.filter { it.sessionId == session.id }.sortedBy { it.ts }) {
            val end = (sample.ts - session.startTs).coerceIn(0L, duration)
            if (sample.screenOn) interval(maxOf(previous, end - MAX_TRACKED_GAP_MS), end, null)
            previous = maxOf(previous, end)
        }
        for (usage in usages.filter { it.sessionId == session.id }) interval(usage.startOffsetMs, usage.endOffsetMs, usage.packageName)
        val active = mutableMapOf<String, Int>()
        val intervals = mutableListOf<ForegroundInterval>()
        var screen = 0
        var previousEvent = 0L
        for ((time, changes) in events) {
            val apps = active.filterValues { it > 0 }.keys.sorted()
            val elapsed = time - previousEvent
            if (screen > 0 && apps.isNotEmpty() && elapsed > 0) {
                // Equal shares avoid counting split-screen time twice; duplicates of one app count once.
                intervals += ForegroundInterval(previousEvent, time, apps)
            }
            for (change in changes) {
                val app = change.app
                if (app == null) screen += change.change
                else active[app] = (active[app] ?: 0) + change.change
            }
            previousEvent = time
        }
        return intervals
    }
}
