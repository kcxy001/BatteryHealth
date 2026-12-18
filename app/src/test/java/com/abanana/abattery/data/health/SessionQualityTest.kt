package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import org.junit.Assert.*
import org.junit.Test

class SessionQualityTest {
    private fun charge() = SessionEntity(
        id = 32, type = SessionEntity.TYPE_CHARGE, startTs = 0, endTs = 3_600_000,
        startSoc = 20, endSoc = 70, startCounterUah = 800_000, endCounterUah = 2_800_000,
        mahDelta = 2000, deltaSoc = 50, avgTempDeciC = 250f, screenOnRatio = 0.1f,
        sampleCount = 121, maxGapSec = 30, interrupted = false,
    )
    private fun samples(session: SessionEntity = charge()): List<SessionSampleEntity> = (0..120).map { index ->
        SessionSampleEntity(id = index.toLong(), sessionId = session.id, ts = index * 30_000L,
            soc = 20 + index * 50 / 120, chargeCounterUah = 800_000L + index * 2_000_000L / 120,
            currentUa = null, voltageMv = 4000, tempDeciC = 250, screenOn = false)
    }

    @Test fun partialChargeCanBeEligibleWithoutReachingOneHundred() {
        val result = SessionQuality.evaluate(charge(), samples())
        assertTrue(result.eligible)
        assertTrue(result.reasons.isEmpty())
        assertEquals(1f, result.coverageRatio, 0.00001f)
        assertEquals(4000, HealthSnapshot.capacity(charge()))
        assertEquals(0.85f, HealthSnapshot.weight(charge()), 0f)
    }

    @Test fun phone574MahInFifteenSecondsCannotHideBehindPlausibleEndpoints() {
        val raw = charge().copy(startSoc = 50, endSoc = 100, startCounterUah = 1_500_000,
            endCounterUah = 2_970_000, mahDelta = 1470)
        val points = listOf(
            SessionSampleEntity(sessionId = 32, ts = 0, soc = 50, chargeCounterUah = 1_500_000,
                currentUa = null, voltageMv = 4000, tempDeciC = 250, screenOn = false),
            SessionSampleEntity(sessionId = 32, ts = 1_800_000, soc = 75, chargeCounterUah = 2_500_000,
                currentUa = null, voltageMv = 4000, tempDeciC = 250, screenOn = false),
            SessionSampleEntity(sessionId = 32, ts = 3_585_000, soc = 100, chargeCounterUah = 3_544_000,
                currentUa = null, voltageMv = 4000, tempDeciC = 250, screenOn = false),
            SessionSampleEntity(sessionId = 32, ts = 3_600_000, soc = 100, chargeCounterUah = 2_970_000,
                currentUa = null, voltageMv = 4000, tempDeciC = 250, screenOn = false),
        )
        assertNotNull(HealthSnapshot.capacity(raw))
        val result = SessionQuality.evaluate(raw, points)
        assertTrue(result.eligible)
        assertEquals(3_585_000L, result.measurement!!.endTs)
        assertEquals(4088, result.measurement!!.capacityMah)
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_REVERSED))
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_JUMP))
        assertTrue(result.evidence.contains("\"elapsedMs\":15000"))
        assertTrue(result.evidence.contains("3544000"))
        assertTrue(result.evidence.contains("2970000"))
        assertTrue(result.evidence.contains("\"fromSoc\":100,\"toSoc\":100"))
    }

    @Test fun missingSeriesCannotClaimNormalOrAbnormalAndPreservesSnapshot() {
        val saved = HealthSnapshot.capture(charge(), 4610, false)
        val result = SessionQuality.evaluate(saved, emptyList())
        assertFalse(result.eligible)
        assertEquals(listOf(SessionQualityReason.DETAILS_UNAVAILABLE), result.reasons)
        assertEquals(saved, HealthSnapshot.capture(saved, 4795, true))
    }

    @Test fun openInterruptedAndCrossBatteryRecordsHaveExplicitExclusions() {
        val cases = listOf(charge().copy(endTs = null) to SessionQualityReason.UNFINISHED,
            charge().copy(interrupted = true) to SessionQualityReason.INTERRUPTED,
            charge().copy(crossesProfileBoundary = true) to SessionQualityReason.PROFILE_BOUNDARY)
        cases.forEach { (session, reason) ->
            assertTrue(SessionQuality.evaluate(session, samples()).reasons.contains(reason))
            assertNull(HealthSnapshot.capacity(session))
        }
    }

    @Test fun missingCounterOrSocIsNotFilledWithZero() {
        val readings = samples().toMutableList()
        readings[2] = readings[2].copy(chargeCounterUah = null, soc = null)
        val result = SessionQuality.evaluate(charge(), readings)
        assertTrue(result.eligible)
        assertTrue(result.measurement!!.startTs > readings[2].ts)
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_MISSING))
        assertTrue(result.reasons.contains(SessionQualityReason.SOC_MISSING))
        assertTrue(result.coverageRatio < 1f)
    }

    @Test fun longGapAndDuplicateTimestampAreExplicitAndNotInventedCoverage() {
        val readings = samples().filter { it.ts !in 30_000L..2_000_000L }
        val result = SessionQuality.evaluate(charge(), readings)
        assertTrue(result.reasons.contains(SessionQualityReason.SAMPLE_GAP))
        assertTrue(result.coverageRatio < 0.5f)
        val duplicate = samples() + samples()[2].copy(id = 1000)
        assertTrue(SessionQuality.evaluate(charge(), duplicate).reasons.contains(SessionQualityReason.TIME_ORDER))
    }

    @Test fun streamedPagesAndListEvaluationHaveIdenticalBoundedEvidence() {
        val accumulator = SessionQuality.Accumulator(charge())
        samples().chunked(7).forEach { page -> page.forEach(accumulator::accept) }
        assertEquals(SessionQuality.evaluate(charge(), samples()), accumulator.finish())
        assertEquals(accumulator.finish(), accumulator.finish())
    }

    @Test fun normalDischargeDirectionIsNotReportedAsCounterReset() {
        val raw = charge().copy(type = SessionEntity.TYPE_DISCHARGE, startSoc = 70, endSoc = 20,
            deltaSoc = -50, startCounterUah = 2_800_000, endCounterUah = 800_000)
        val readings = samples().map { it.copy(soc = 90 - it.soc!!,
            chargeCounterUah = 3_600_000L - it.chargeCounterUah!!) }
        val result = SessionQuality.evaluate(raw, readings)
        assertEquals(listOf(SessionQualityReason.NOT_CHARGE), result.reasons)
        assertEquals(1f, result.coverageRatio, 0f)
    }

    @Test fun chargeTailAlsoRejectsTheInternalPhoneJump() {
        val tail = samples().takeLast(4).mapIndexed { index, sample ->
            sample.copy(ts = index * 15_000L, soc = 100,
                chargeCounterUah = listOf(3_500_000L, 3_530_000L, 3_544_000L, 2_970_000L)[index])
        }
        assertNull(ChargeTailAnalysis.analyze(tail).rateMahPerH)
        assertNotNull(ChargeTailAnalysis.analyze(samples().takeLast(4)).rateMahPerH)
    }

    @Test fun fullOfflineSessionThirtyTwoRetainsItsOriginalSnapshotAndExposesActualJumpEvidence() {
        val saved = charge().copy(startTs = 1672890606993L, endTs = 1672894264278L,
            startSoc = 17, endSoc = 100, startCounterUah = 570000L, endCounterUah = 3271000L,
            mahDelta = 2701, deltaSoc = 83, sampleCount = 364, maxGapSec = 42,
            weight = 1f, capacityEstMah = 3254, healthDesignMah = 4610,
            healthPercent = 70.58568572998047f, healthEstimateVersion = 2, healthBackfilled = false)
        val readings = javaClass.getResourceAsStream("/phone-charge-session32.tsv")!!.bufferedReader().use { reader ->
            reader.readLines().drop(1).filter { it.isNotBlank() }.map { line ->
                val columns = line.split('\t')
                SessionSampleEntity(id = columns[0].toLong(), sessionId = 32, ts = columns[1].toLong(),
                    soc = columns[2].toIntOrNull(), chargeCounterUah = columns[3].toLongOrNull(),
                    currentUa = null, voltageMv = null, tempDeciC = null, screenOn = false)
            }
        }
        assertEquals(364, readings.size)
        val result = SessionQuality.evaluate(saved, readings)
        assertTrue(result.eligible)
        assertTrue(result.measurement!!.endTs <= 1672892805564L)
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_REVERSED))
        assertTrue(result.reasons.contains(SessionQualityReason.COUNTER_JUMP))
        assertTrue(result.evidence.contains("\"fromTs\":1672892805564,\"toTs\":1672892820620"))
        assertTrue(result.evidence.contains("\"elapsedMs\":15056"))
        val secondJump = readings.single { it.id == 8307L } to readings.single { it.id == 8308L }
        assertEquals(171_000L, secondJump.second.chargeCounterUah!! - secondJump.first.chargeCounterUah!!)
        assertEquals(15_038L, secondJump.second.ts - secondJump.first.ts)
        val secondJumpEvidence = "{\"reason\":\"counter_jump\",\"fromTs\":1672893181553," +
            "\"toTs\":1672893196591,\"elapsedMs\":15038,\"fromCounterUah\":3100000," +
            "\"toCounterUah\":3271000,\"fromSoc\":100,\"toSoc\":100}"
        assertTrue("The later positive 171 mAh jump must retain its own raw evidence",
            result.evidence.contains(secondJumpEvidence))
        assertEquals(saved, HealthSnapshot.capture(saved, 4795, true))
        assertEquals(saved, HealthSnapshot.capture(saved, 4795, true, result.measurement))
        assertTrue(HealthAggregation.select(listOf(saved), "original", emptySet()).isEmpty())
    }
}
