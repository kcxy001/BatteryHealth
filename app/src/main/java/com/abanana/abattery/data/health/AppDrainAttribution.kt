package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionAppUsageEntity
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import java.util.TreeMap

/** Counter changes during foreground time, including screen/system drain; 90-second gate is fixed. */
internal object AppDrainAttribution {
    data class App(val packageName: String, val foregroundMs: Long, val avgMahPerH: Float)
    data class Result(val apps: List<App>, val coverage: Float, val sessionCount: Int)

    fun analyze(sessions: List<SessionEntity>, samples: Map<Long, List<SessionSampleEntity>>,
        usages: Map<Long, List<SessionAppUsageEntity>>): Result = Accumulator().also { accumulator ->
        sessions.forEach { accumulator.add(it, samples[it.id].orEmpty(), usages[it.id].orEmpty()) }
    }.finish()

    /** Stores app totals and one previous reading, so callers can release each sample page. */
    class Accumulator {
        private val weighted = HashMap<String, Pair<Long, Double>>()
        private val validSessionIds = mutableSetOf<Long>()
        var screenOnMs = 0L
            private set
        val sessionCount: Int get() = validSessionIds.size

        fun begin(session: SessionEntity, usages: List<SessionAppUsageEntity>): SessionAccumulator = SessionAccumulator(session, usages)

        fun add(session: SessionEntity, samples: List<SessionSampleEntity>, usages: List<SessionAppUsageEntity>) {
            val one = begin(session, usages)
            samples.sortedWith(compareBy<SessionSampleEntity> { it.ts }.thenBy { it.id }).forEach(one::accept)
        }

        inner class SessionAccumulator(private val session: SessionEntity, usages: List<SessionAppUsageEntity>) {
            private val intervals = appIntervals(session, usages)
            private var intervalIndex = 0
            private var previous: SessionSampleEntity? = null

            fun accept(sample: SessionSampleEntity) {
                val endTs = session.endTs ?: return
                if (session.type != SessionEntity.TYPE_DISCHARGE || session.interrupted || session.crossesProfileBoundary ||
                    sample.sessionId != session.id || sample.ts !in session.startTs..endTs) return
                val a = previous
                previous = sample
                if (a == null) return
                val firstCounter = a.chargeCounterUah ?: return
                val lastCounter = sample.chargeCounterUah ?: return
                val elapsed = sample.ts - a.ts
                val drop = firstCounter - lastCounter
                if (!a.screenOn || !sample.screenOn || elapsed !in 1..MAX_SAMPLE_GAP_MS ||
                    firstCounter !in 0..MAX_COUNTER_UAH || lastCounter !in 0..MAX_COUNTER_UAH ||
                    drop < 0 || drop > MAX_COUNTER_RATE_UAH_PER_H * elapsed / 3_600_000L) return
                screenOnMs += elapsed
                val start = a.ts - session.startTs
                val end = sample.ts - session.startTs
                while (intervalIndex < intervals.size && intervals[intervalIndex].endOffsetMs <= start) intervalIndex++
                var index = intervalIndex
                while (index < intervals.size && intervals[index].startOffsetMs < end) {
                    val interval = intervals[index++]
                    val overlap = minOf(end, interval.endOffsetMs) - maxOf(start, interval.startOffsetMs)
                    if (overlap <= 0) continue
                    val share = overlap / interval.packages.size
                    val remainder = overlap % interval.packages.size
                    interval.packages.forEachIndexed { appIndex, pkg ->
                        val ms = share + if (appIndex < remainder) 1 else 0
                        if (ms > 0) {
                            val old = weighted[pkg] ?: (0L to 0.0)
                            weighted[pkg] = (old.first + ms) to (old.second + drop / 1000.0 * ms / elapsed)
                            validSessionIds += session.id
                        }
                    }
                }
            }
        }

        fun finish(): Result {
            val apps = weighted.entries.filter { it.value.first >= MIN_APP_TOTAL_MS }
                .sortedByDescending { it.value.second }.map { (pkg, total) ->
                    App(pkg, total.first, (total.second / (total.first / 3_600_000.0)).toFloat())
                }.filter { it.avgMahPerH.isFinite() && it.avgMahPerH in 50f..5000f }
            val coverage = if (screenOnMs > 0) (apps.sumOf { it.foregroundMs }.toFloat() / screenOnMs).coerceIn(0f, 1f) else 0f
            return Result(apps, coverage, sessionCount)
        }
    }

    /** A valid pair has both screens on and <=90 s, so its whole span is measured screen-on time. */
    private fun appIntervals(session: SessionEntity, usages: List<SessionAppUsageEntity>): List<ScreenTimeAttribution.ForegroundInterval> {
        data class Event(val app: String, val change: Int)
        val duration = ((session.endTs ?: session.lastSampleTs) - session.startTs).coerceAtLeast(0L)
        val events = TreeMap<Long, MutableList<Event>>()
        for (usage in usages) {
            if (usage.sessionId != session.id) continue
            val start = usage.startOffsetMs.coerceIn(0L, duration)
            val end = usage.endOffsetMs.coerceIn(0L, duration)
            if (end <= start) continue
            events.getOrPut(start) { mutableListOf() } += Event(usage.packageName, 1)
            events.getOrPut(end) { mutableListOf() } += Event(usage.packageName, -1)
        }
        val active = mutableMapOf<String, Int>()
        val intervals = mutableListOf<ScreenTimeAttribution.ForegroundInterval>()
        var previous = 0L
        for ((time, changes) in events) {
            val apps = active.filterValues { it > 0 }.keys.sorted()
            if (time > previous && apps.isNotEmpty()) intervals += ScreenTimeAttribution.ForegroundInterval(previous, time, apps)
            changes.forEach { active[it.app] = (active[it.app] ?: 0) + it.change }
            previous = time
        }
        return intervals
    }

    private const val MIN_APP_TOTAL_MS = 20 * 60_000L
    private const val MAX_SAMPLE_GAP_MS = 90_000L
    private const val MAX_COUNTER_UAH = 30_000_000L
    private const val MAX_COUNTER_RATE_UAH_PER_H = 30_000_000L
}
