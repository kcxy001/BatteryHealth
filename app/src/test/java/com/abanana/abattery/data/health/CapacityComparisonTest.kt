package com.abanana.abattery.data.health

import org.junit.Assert.*
import org.junit.Test

class CapacityComparisonTest {
    private fun measurements(values: List<Int>) = values.mapIndexed { index, capacity ->
        CapacityComparisons.Measurement("original", (100 - index).toLong(), capacity, 1f, 4610, 2)
    }

    @Test fun groupsAreNonOverlappingAndKeepTheirOwnTimesAndWeights() {
        val rows = measurements(List(10) { 4000 } + List(10) { 4400 })
        val result = CapacityComparisons.compare(rows)
        assertEquals(4000, result.recent.capacityMah)
        assertEquals(4400, result.previous.capacityMah)
        assertEquals(-400, result.deltaMah)
        assertTrue(result.recent.fromMs!! > result.previous.toMs!!)
        val weighted = rows.take(2).mapIndexed { i, m -> m.copy(capacityMah = if (i == 0) 5000 else 4000, weight = if (i == 0) 1f else .5f) }
        assertEquals(4667, CapacityComparisons.compare(weighted).recent.capacityMah)
    }

    @Test fun isolatedOutlierDoesNotClaimPersistentDirection() {
        val result = CapacityComparisons.compare(measurements(listOf(3000) + List(21) { 4500 }))
        assertEquals(CapacityDirection.NONE, result.direction)
    }

    @Test fun severalSubsequentMeasurementsCanSupportDirectionWithoutChangingCapacity() {
        val result = CapacityComparisons.compare(measurements(List(12) { 4000 } + List(10) { 4600 }))
        assertEquals(CapacityDirection.DOWN, result.direction)
        assertEquals(4000, result.recent.capacityMah)
        assertEquals(4480, result.previous.capacityMah)
    }

    @Test fun insufficientDataBaselineAndMethodChangesAreExplicit() {
        val rows = measurements(List(20) { 4500 })
        assertEquals(ComparisonStatus.ACCUMULATING, CapacityComparisons.compare(rows.take(14)).status)
        assertEquals(ComparisonStatus.BASELINE_CHANGED, CapacityComparisons.compare(rows, "original", 5000).status)
        assertEquals(ComparisonStatus.BASELINE_CHANGED, CapacityComparisons.compare(rows.mapIndexed { i, m -> if (i == 11) m.copy(profileId = "new") else m }).status)
        assertEquals(ComparisonStatus.METHOD_CHANGED, CapacityComparisons.compare(rows.mapIndexed { i, m -> if (i == 11) m.copy(methodVersion = 3) else m }).status)
        assertNull(CapacityComparisons.compare(emptyList()).deltaMah)
    }

    @Test fun chartQueryIncludesOnlyTheRequiredCenteredMarginAndAllSavedDoesNotOverflow() {
        val now = 1000 * HealthChartWindow.DAY_MS
        assertEquals(now - 16 * HealthChartWindow.DAY_MS, HealthChartWindow.queryStart(now, 1, 30))
        assertEquals(now - 365 * HealthChartWindow.DAY_MS, HealthChartWindow.queryStart(now, 365, 0))
        assertEquals(Long.MIN_VALUE, HealthChartWindow.queryStart(now, 0, 30))
        assertTrue(HealthChartWindow.valid(1))
        assertFalse(HealthChartWindow.valid(366))
    }
}
