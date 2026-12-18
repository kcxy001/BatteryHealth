package com.abanana.abattery.data.diagnostics

import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow

data class CollectionReading(val id: Long, val sessionId: Long, val ts: Long, val mode: Int,
    val soc: Int?, val counter: Long?, val voltage: Int?, val temperature: Int?, val current: Int?)
data class CollectionModeSummary(val mode: Int, val total: Int, val valid: Int, val p50Sec: Int?, val p90Sec: Int?,
    val longestGapSec: Long, val majorGaps: Int, val availability: List<Int>)
data class CollectionWindowSummary(val fromMs: Long, val untilMs: Long, val lastSampleMs: Long?,
    val total: Int, val valid: Int, val longestGapSec: Long, val modes: List<CollectionModeSummary>)
data class CollectionQualitySnapshot(val computedAtMs: Long, val lastSampleMs: Long?, val windows: List<CollectionWindowSummary>)

class CollectionQualityAccumulator(private val fromMs: Long, private val untilMs: Long) {
    private class Mode {
        var total = 0
        var valid = 0
        var longest = 0L
        val fields = IntArray(5)
        val histogram = IntArray(1900)
    }
    private val modes = Array(3) { Mode() }
    private var pending: CollectionReading? = null
    private var previous: CollectionReading? = null
    private var longest = 0L
    private var last: Long? = null

    fun accept(row: CollectionReading) {
        if (row.ts !in fromMs..untilMs) return
        if (pending?.ts == row.ts) { pending = row; return }
        pending?.let(::commit)
        pending = row
    }
    private fun commit(row: CollectionReading) {
        val mode = modes[row.mode.coerceIn(0, 2)]
        val available = listOf(row.soc != null && row.soc in 0..100,
            row.counter != null && row.counter > 0, row.voltage != null && row.voltage > 0,
            row.temperature != null && row.temperature in -400..1000,
            row.current != null && kotlin.math.abs(row.current.toLong()) <= 30_000_000L)
        mode.total++
        if (available[0] && available[1]) mode.valid++
        available.forEachIndexed { i, value -> if (value) mode.fields[i]++ }
        previous?.let { old ->
            val gap = ((row.ts - old.ts).coerceAtLeast(0) + 999) / 1000
            longest = maxOf(longest, gap)
            if (old.mode == row.mode && old.sessionId == row.sessionId) {
                mode.longest = maxOf(mode.longest, gap)
                val index = if (gap < 1800) gap.toInt() else 1800 + (ln(gap / 1800.0) / ln(1.1)).toInt()
                mode.histogram[index.coerceIn(mode.histogram.indices)]++
            }
        }
        previous = row
        last = row.ts
    }
    private fun seconds(bin: Int): Int = if (bin < 1800) bin else (1800 * 1.1.pow(bin - 1800)).toInt()
    private fun percentile(histogram: IntArray, quantile: Double): Int? {
        val target = ceil(histogram.sum() * quantile).toInt()
        if (target == 0) return null
        var count = 0
        histogram.forEachIndexed { i, value -> count += value; if (count >= target) return seconds(i) }
        return null
    }
    fun finish(): CollectionWindowSummary {
        pending?.let(::commit)
        pending = null
        val result = modes.mapIndexed { index, mode ->
            val median = percentile(mode.histogram, .5)
            val threshold = maxOf(120, (median ?: 0) * 3)
            val gaps = mode.histogram.indices.sumOf { if (seconds(it) > threshold) mode.histogram[it] else 0 }
            CollectionModeSummary(index, mode.total, mode.valid, median, percentile(mode.histogram, .9),
                mode.longest, gaps, mode.fields.toList())
        }
        return CollectionWindowSummary(fromMs, untilMs, last, result.sumOf { it.total }, result.sumOf { it.valid }, longest, result)
    }
}
