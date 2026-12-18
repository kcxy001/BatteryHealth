package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import org.junit.Assert.*
import org.junit.Test

class ChargeSegmentRegressionTest {
    private fun fixture(id: Long) = javaClass.getResourceAsStream("/phone-charge-session$id.tsv")!!
        .bufferedReader().use { reader -> reader.readLines().drop(1).map { line ->
            val c = line.split('\t')
            SessionSampleEntity(id = c[0].toLong(), sessionId = id, ts = c[1].toLong(),
                soc = c[2].toInt(), chargeCounterUah = c[3].toLong(), currentUa = null,
                voltageMv = null, tempDeciC = null, screenOn = false)
        } }

    private fun session(id: Long, start: Long, end: Long, a: Int, b: Int, ccA: Long, ccB: Long) =
        SessionEntity(id = id, type = 0, startTs = start, endTs = end, startSoc = a, endSoc = b,
            startCounterUah = ccA, endCounterUah = ccB, mahDelta = ((ccB - ccA) / 1000).toInt(),
            deltaSoc = b - a, avgTempDeciC = null, screenOnRatio = null,
            sampleCount = 0, maxGapSec = 16, interrupted = false)

    @Test fun lowPowerNetDischargeMustNotDiscardTheLaterContinuousCharge() {
        val s = session(65, 1673323847840, 1673334750611, 36, 81, 1664000, 3806000)
        val result = SessionQuality.evaluate(s, fixture(65))
        println("phone65=" + result.evidence)
        assertTrue("The archived low-power session has a usable later charge interval", result.eligible)
        val m = result.measurement!!
        assertEquals(25, m.startSoc); assertEquals(81, m.endSoc)
        assertEquals(1673332349633L, m.startTs)
        assertEquals(4732, m.capacityMah); assertEquals(0.85f, m.weight, 0f)
        assertTrue(result.reasons.contains(SessionQualityReason.NET_DISCHARGE))
        assertFalse(result.reasons.contains(SessionQualityReason.COUNTER_REVERSED))
        assertTrue(result.coverageRatio < .3f)
    }

    @Test fun wirelessGaugeJumpMustNotDiscardTheContinuousChargeBeforeIt() {
        val s = session(67, 1673351281890, 1673356576341, 37, 100, 1710000, 4737000)
        val result = SessionQuality.evaluate(s, fixture(67))
        assertTrue("The archived wireless session has a usable interval before the jump", result.eligible)
        val m = result.measurement!!
        assertEquals(37, m.startSoc); assertEquals(93, m.endSoc)
        assertEquals(1673356289471L, m.endTs)
        assertEquals(4811, m.capacityMah); assertEquals(0.85f, m.weight, 0f)
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_JUMP))
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_REVERSED))
        println("phone67=" + result.evidence)
    }

    private fun point(ts: Long, soc: Int?, cc: Long?) = SessionSampleEntity(sessionId = 1,
        ts = ts, soc = soc, chargeCounterUah = cc, currentUa = null, voltageMv = null,
        tempDeciC = null, screenOn = false)
    private fun record(points: List<SessionSampleEntity>) = session(1, points.first().ts, points.last().ts,
        points.first().soc!!, points.last().soc!!, points.first().chargeCounterUah!!, points.last().chargeCounterUah!!)

    @Test fun cumulativeTinyNetDrainCannotBecomeAChargeMeasurement() {
        val points = (0..120).map { point(it * 30_000L, 70 - it / 12, 3_300_000L - it * 4_000L) }
        val result = SessionQuality.evaluate(record(points), points)
        assertFalse(result.eligible); assertNull(result.measurement)
    }

    @Test fun aGaugeJumpCannotManufactureAnEligibleSocSpan() {
        val points = listOf(point(0, 20, 1_000_000), point(30_000, 25, 1_240_000),
            point(45_000, 80, 3_880_000), point(75_000, 85, 4_120_000))
        val result = SessionQuality.evaluate(record(points), points)
        assertFalse(result.eligible); assertNull(result.measurement)
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_JUMP))
    }

    @Test fun longGapCannotBridgeTwoInsufficientChargeIntervals() {
        val points = listOf(point(0, 20, 1_000_000), point(30_000, 25, 1_240_000),
            point(7_200_000, 80, 3_880_000), point(7_230_000, 85, 4_120_000))
        val result = SessionQuality.evaluate(record(points), points)
        assertFalse(result.eligible); assertNull(result.measurement)
        assertTrue(result.reasons.contains(SessionQualityReason.SAMPLE_GAP))
    }

    @Test fun missingReadingsSplitMeasurementsInsteadOfBeingFilledOrBridged() {
        val points = listOf(point(0, 20, 1_000_000), point(600_000, 40, 1_960_000),
            point(900_000, null, null), point(1_200_000, 50, 2_440_000), point(1_800_000, 60, 2_920_000))
        val result = SessionQuality.evaluate(record(points), points)
        assertTrue(result.eligible); assertEquals(20, result.measurement!!.deltaSoc)
        assertEquals(600_000L, result.measurement!!.endTs)
        assertEquals(4800, result.measurement!!.capacityMah)
    }

    @Test fun eachChargingRecordUsesOnlyItsWidestQualifiedInterval() {
        val points = listOf(point(0, 20, 1_000_000), point(600_000, 40, 1_960_000),
            point(900_000, null, null), point(1_200_000, 50, 2_440_000), point(2_100_000, 80, 3_880_000))
        val result = SessionQuality.evaluate(record(points), points)
        assertTrue(result.eligible); assertEquals(30, result.measurement!!.deltaSoc)
        assertEquals(.6f, result.measurement!!.weight, 0f)
        val stream = ChargeSegmentAnalysis.Accumulator()
        points.forEach(stream::accept); stream.finish()
        assertEquals(2, stream.validSegmentCount)
    }

    @Test fun partialChargeRemainsUsableWhenThePhysicalSessionHasANetSocDrop() {
        val points = listOf(point(0, 90, 4_300_000), point(1_800_000, 80, 3_800_000),
            point(3_600_000, 95, 4_500_000), point(5_400_000, 60, 2_800_000))
        val result = SessionQuality.evaluate(record(points), points)
        assertTrue(result.eligible); assertEquals(15, result.measurement!!.deltaSoc)
        assertEquals(80, result.measurement!!.startSoc); assertEquals(95, result.measurement!!.endSoc)
    }

    @Test fun interruptedOpenAndCrossBatterySessionsStayExcludedDespiteUsableIntervals() {
        val s = session(67, 1673351281890, 1673356576341, 37, 100, 1710000, 4737000)
        listOf(s.copy(endTs = null), s.copy(interrupted = true), s.copy(crossesProfileBoundary = true)).forEach {
            assertFalse(SessionQuality.evaluate(it, fixture(67)).eligible)
        }
    }

    @Test fun pageBoundariesCannotChangeTheSelectedRealMeasurement() {
        val s = session(65, 1673323847840, 1673334750611, 36, 81, 1664000, 3806000)
        val readings = fixture(65)
        val accumulator = SessionQuality.Accumulator(s)
        readings.chunked(256).forEach { it.forEach(accumulator::accept) }
        assertEquals(SessionQuality.evaluate(s, readings), accumulator.finish())
        assertEquals(accumulator.finish(), accumulator.finish())
    }

    @Test fun segmentSnapshotUsesSegmentWeightAndPreservesOriginalEndpointsAndOlderSnapshot() {
        val s = session(67, 1673351281890, 1673356576341, 37, 100, 1710000, 4737000)
        val m = SessionQuality.evaluate(s, fixture(67)).measurement!!
        val saved = HealthSnapshot.capture(s, 4795, true, m)
        assertEquals(4811, saved.capacityEstMah); assertEquals(.85f, saved.weight!!, 0f)
        assertEquals(s.deltaSoc, saved.deltaSoc); assertEquals(s.mahDelta, saved.mahDelta)
        assertEquals(s.startTs, saved.startTs); assertEquals(s.endTs, saved.endTs)
        val legacy = s.copy(capacityEstMah = 4500, healthDesignMah = 4610,
            healthPercent = 97.61388f, weight = 1f, healthEstimateVersion = 2)
        assertEquals(legacy, HealthSnapshot.capture(legacy, 4795, true, m))
        val projected = m.project(legacy, 4795)
        assertEquals(56, projected.deltaSoc); assertEquals(4811, HealthAggregation.capacity(listOf(projected)))
        assertEquals(legacy.id, projected.id); assertEquals(legacy.profileId, projected.profileId)
    }

    @Test fun ordinaryEndpointRoundingKeepsTheCompleteChargeMeasurement() {
        val points = listOf(point(0, 31, 1_443_000), point(900_000, 85, 3_981_000),
            point(915_000, 84, 3_978_000))
        val s = record(points)
        val result = SessionQuality.evaluate(s, points)
        assertTrue(result.eligible)
        assertFalse(result.measurement!!.isPartial(s))
        assertEquals(4783, result.measurement!!.capacityMah)
    }

    @Test fun endpointRoundingCannotEraseAnEarlierQualifiedTenPointInterval() {
        val points = listOf(point(0, 20, 1_000_000), point(300_000, 30, 1_480_000),
            point(315_000, 29, 1_477_000))
        val result = SessionQuality.evaluate(record(points), points)
        assertTrue(result.eligible); assertEquals(10, result.measurement!!.deltaSoc)
        assertEquals(4800, result.measurement!!.capacityMah)
    }
}
