package com.abanana.abattery.data.health

import com.abanana.abattery.domain.model.BatteryCapacityRules

import com.abanana.abattery.domain.model.HealthPoint
import com.abanana.abattery.domain.model.TimePoint

object ChartAnalysis {
    fun opacity(weight: Float): Float = if (weight.isFinite()) weight.coerceIn(0f, 1f) else 0f

    /** Split before reducing so no bucket can erase a missing reading or a time gap. */
    fun segments(points: List<TimePoint>): List<List<TimePoint>> {
        val result = mutableListOf<List<TimePoint>>()
        var segment = mutableListOf<TimePoint>()
        for (point in points.sortedBy { it.ts }) {
            val previous = segment.lastOrNull()
            if (point.value == null || !point.value.isFinite() ||
                (previous != null && point.ts - previous.ts > maxOf(previous.gapLimitMs, point.gapLimitMs))) {
                if (segment.isNotEmpty()) result += segment
                segment = mutableListOf()
            }
            if (point.value != null && point.value.isFinite()) segment += point
        }
        if (segment.isNotEmpty()) result += segment
        return result
    }

    /** First, last, minimum and maximum per time bucket preserve short peaks. */
    fun reduce(segment: List<TimePoint>, startMs: Long, endMs: Long, buckets: Int): List<TimePoint> {
        val bucketMs = ((endMs - startMs).coerceAtLeast(1L).toDouble() / buckets.coerceAtLeast(1)).coerceAtLeast(1.0)
        return segment.groupBy { ((it.ts - startMs) / bucketMs).toLong() }.values.flatMap { bucket ->
            listOf(bucket.first(), bucket.minBy { it.value!! }, bucket.maxBy { it.value!! }, bucket.last())
                .distinctBy { it.ts }.sortedBy { it.ts }
        }
    }

    /** Centered date window, weighted from valid capacity snapshots; raw records stay immutable. */
    fun smooth(points: List<HealthPoint>, days: Int): List<TimePoint> {
        if (days <= 0) return emptyList()
        val halfWindowMs = days.coerceIn(1, 30) * 86_400_000L / 2
        val sorted = points.filter {
            it.weight.isFinite() && it.weight > 0f && it.percent.isFinite() &&
                it.capacityMah in BatteryCapacityRules.MAH_RANGE && it.designMah in BatteryCapacityRules.MAH_RANGE
        }.sortedBy { it.ts }
        var left = 0
        var right = 0
        var total = 0.0
        var weights = 0.0
        fun contribution(point: HealthPoint) = point.capacityMah * 100.0 / point.designMah * point.weight
        return sorted.map { point ->
            // Both boundaries are inclusive, including fractional days and future records.
            while (right < sorted.size && sorted[right].ts <= point.ts + halfWindowMs) {
                val next = sorted[right++]
                total += contribution(next)
                weights += next.weight
            }
            while (left < right && sorted[left].ts < point.ts - halfWindowMs) {
                val old = sorted[left++]
                total -= contribution(old)
                weights -= old.weight
            }
            // Completed charges are discrete events, so their date gaps do not break the trend.
            // The window controls estimation only; live reading charts retain their gap limits.
            TimePoint(point.ts, (total / weights).toFloat(), Long.MAX_VALUE)
        }
    }
}
