package com.abanana.abattery.data.diagnostics

import org.junit.Assert.*
import org.junit.Test

class CollectionQualityTest {
    private fun reading(id: Long, ts: Long, mode: Int = 0, session: Long = 1) =
        CollectionReading(id, session, ts, mode, 50, 2_000_000, 4000, 250, -100000)

    @Test fun duplicatedTransitionEndpointsCountOnceAcrossPageBoundaries() {
        val accumulator = CollectionQualityAccumulator(0, 100_000)
        accumulator.accept(reading(1, 10_000))
        accumulator.accept(reading(2, 20_000))
        accumulator.accept(reading(3, 20_000, mode = 1, session = 2))
        accumulator.accept(reading(4, 30_000, mode = 1, session = 2))
        val result = accumulator.finish()
        assertEquals(3, result.total)
        assertEquals(1, result.modes[0].total)
        assertEquals(2, result.modes[1].total)
        assertEquals(10, result.modes[1].p50Sec)
    }

    @Test fun modesAndSessionsDoNotTurnTransitionsIntoSamplingIntervals() {
        val accumulator = CollectionQualityAccumulator(0, 2_000_000)
        accumulator.accept(reading(1, 0))
        accumulator.accept(reading(2, 10_000))
        accumulator.accept(reading(3, 1_000_000, mode = 2, session = 2))
        accumulator.accept(reading(4, 1_300_000, mode = 2, session = 2))
        val result = accumulator.finish()
        assertEquals(10, result.modes[0].p50Sec)
        assertEquals(300, result.modes[2].p50Sec)
        assertEquals(990L, result.longestGapSec)
        assertEquals(0, result.modes[2].majorGaps)
    }

    @Test fun fieldAvailabilityAndLargeGapsAreObservedWithoutInferringOldSettings() {
        val accumulator = CollectionQualityAccumulator(0, 1_000_000)
        accumulator.accept(reading(1, 0))
        accumulator.accept(reading(2, 10_000).copy(counter = null, current = null))
        accumulator.accept(reading(3, 20_000).copy(voltage = null))
        accumulator.accept(reading(4, 620_000))
        val result = accumulator.finish()
        assertEquals(3, result.valid)
        assertEquals(listOf(4, 3, 3, 4, 3), result.modes[0].availability)
        assertEquals(1, result.modes[0].majorGaps)
        assertEquals(600L, result.modes[0].longestGapSec)
    }

    @Test fun boundariesAreClosedAndOldOrFutureRowsAreExcluded() {
        val accumulator = CollectionQualityAccumulator(100, 200)
        listOf(99L, 100, 200, 201).forEachIndexed { i, ts -> accumulator.accept(reading(i.toLong(), ts)) }
        val result = accumulator.finish()
        assertEquals(2, result.total)
        assertEquals(200L, result.lastSampleMs)
        assertEquals(0, CollectionQualityAccumulator(100, 200).finish().total)
    }
}
