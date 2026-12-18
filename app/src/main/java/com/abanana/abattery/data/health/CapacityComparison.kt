package com.abanana.abattery.data.health

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ComparisonStatus { ACCUMULATING, COMPARABLE, BASELINE_CHANGED, METHOD_CHANGED }
enum class CapacityDirection { NONE, UP, DOWN }

data class CapacityGroup(val count: Int, val capacityMah: Int?, val fromMs: Long?, val toMs: Long?)
data class CapacityComparison(
    val recent: CapacityGroup = CapacityGroup(0, null, null, null),
    val previous: CapacityGroup = CapacityGroup(0, null, null, null),
    val status: ComparisonStatus = ComparisonStatus.ACCUMULATING,
    val deltaMah: Int? = null,
    val direction: CapacityDirection = CapacityDirection.NONE,
)

object CapacityComparisons {
    data class Measurement(val profileId: String, val ts: Long, val capacityMah: Int, val weight: Float,
        val designMah: Int?, val methodVersion: Int)

    private fun group(rows: List<Measurement>): CapacityGroup {
        val total = rows.sumOf { it.weight.toDouble() }
        val capacity = if (total > 0) (rows.sumOf { it.capacityMah * it.weight.toDouble() } / total).roundToInt() else null
        return CapacityGroup(rows.size, capacity, rows.minOfOrNull { it.ts }, rows.maxOfOrNull { it.ts })
    }
    private fun noise(rows: List<Measurement>): Double {
        if (rows.size < 2) return Double.POSITIVE_INFINITY
        val mean = rows.map { it.capacityMah }.average()
        return rows.sumOf { (it.capacityMah - mean) * (it.capacityMah - mean) } / (rows.size - 1) / rows.size
    }
    private fun consistent(rows: List<Measurement>) = rows.map { it.profileId to it.designMah }.distinct().size == 1 &&
        rows.all { it.designMah != null }

    fun compare(input: List<Measurement>, currentProfileId: String? = null, currentDesignMah: Int? = null): CapacityComparison {
        val rows = input.filter { it.weight.isFinite() && it.weight > 0 && it.capacityMah in 500..30000 }
            .sortedByDescending { it.ts }.take(32)
        val recent = group(rows.take(10))
        val previous = group(rows.drop(10).take(10))
        val pair = rows.take(20)
        val status = when {
            pair.isNotEmpty() && (!consistent(pair) ||
                (currentProfileId != null && pair.any { it.profileId != currentProfileId }) ||
                (currentDesignMah != null && pair.any { it.designMah != currentDesignMah })) -> ComparisonStatus.BASELINE_CHANGED
            pair.map { it.methodVersion }.distinct().size > 1 -> ComparisonStatus.METHOD_CHANGED
            recent.count < 10 || previous.count < 5 -> ComparisonStatus.ACCUMULATING
            else -> ComparisonStatus.COMPARABLE
        }
        val delta = if (status == ComparisonStatus.COMPARABLE) recent.capacityMah!! - previous.capacityMah!! else null
        // Overlapping windows are supporting observations, not independent experiments or a lifetime prediction.
        val signs = (0..2).map { offset ->
            val current = rows.drop(offset).take(10)
            val old = rows.drop(offset + 10).take(10)
            val all = current + old
            if (current.size != 10 || old.size < 5 || !consistent(all) || all.map { it.methodVersion }.distinct().size != 1) 0
            else {
                val oldCapacity = group(old).capacityMah!!
                val difference = group(current).capacityMah!! - oldCapacity
                val threshold = maxOf(oldCapacity * .03, 2 * sqrt(noise(current) + noise(old)))
                if (abs(difference) <= threshold) 0 else if (difference > 0) 1 else -1
            }
        }
        val direction = when {
            status != ComparisonStatus.COMPARABLE -> CapacityDirection.NONE
            signs.all { it == 1 } -> CapacityDirection.UP
            signs.all { it == -1 } -> CapacityDirection.DOWN
            else -> CapacityDirection.NONE
        }
        return CapacityComparison(recent, previous, status, delta, direction)
    }
}
