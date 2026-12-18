package com.abanana.abattery.data.monitor

import com.abanana.abattery.data.db.BatterySampleEntity
import com.abanana.abattery.data.db.SessionEntity
import org.junit.Assert.*
import org.junit.Test

class SessionTransitionsTest {
    private fun session() = SessionEntity(type = SessionEntity.TYPE_CHARGE, startTs = 1000, endTs = null,
        startSoc = 20, endSoc = null, startCounterUah = 1_000_000, endCounterUah = null,
        mahDelta = null, deltaSoc = null, avgTempDeciC = null, screenOnRatio = null,
        sampleCount = 3, maxGapSec = 15, interrupted = false, sumTempDeciC = 550,
        tempSamples = 2, screenOnMs = 90_000, activeMs = 120_000, lastSampleTs = 60_000,
        profileId = "profile-a", uuid = "physical-session", capacityEstMah = 4900,
        healthDesignMah = 5000, healthPercent = 98f, weight = .85f)

    private fun sample(temp: Int? = null) = BatterySampleEntity(timestampMs = 1_260_000,
        soc = 90, chargeCounterUah = 5_000_000, currentUa = null, voltageMv = null,
        tempDeciC = temp, chargeStatus = 2, plugged = 1, screenOn = true)

    @Test fun counterConversionKeepsDirectionTruncationAndResetRejection() {
        assertEquals(1234, SessionTransitions.deltaMah(SessionEntity.TYPE_CHARGE, 1_000_000, 2_234_999))
        assertEquals(1234, SessionTransitions.deltaMah(SessionEntity.TYPE_DISCHARGE, 2_234_999, 1_000_000))
        assertEquals(0, SessionTransitions.deltaMah(SessionEntity.TYPE_CHARGE, 1_000_000, 1_000_000))
        assertNull(SessionTransitions.deltaMah(SessionEntity.TYPE_CHARGE, 2_000_000, 1_000_000))
        assertNull(SessionTransitions.deltaMah(SessionEntity.TYPE_DISCHARGE, 1_000_000, 2_000_000))
        assertNull(SessionTransitions.deltaMah(SessionEntity.TYPE_CHARGE, null, 1_000_000))
        assertEquals(29999, SessionTransitions.deltaMah(SessionEntity.TYPE_CHARGE, 0, 29_999_999))
        assertNull(SessionTransitions.deltaMah(SessionEntity.TYPE_CHARGE, 0, 30_000_000))
    }

    @Test fun longGapsRetainActualGapButCapTrackedTimeAndIgnoreMissingTemperature() {
        val before = session()
        val updated = SessionTransitions.accumulate(before, sample(), true, 1_260_000)
        assertEquals(720_000L, updated.activeMs)
        assertEquals(690_000L, updated.screenOnMs)
        assertEquals(1200, updated.maxGapSec)
        assertEquals(550L, updated.sumTempDeciC)
        assertEquals(2, updated.tempSamples)
        assertEquals(4, updated.sampleCount)
        assertEquals(before, updated.copy(activeMs = before.activeMs, screenOnMs = before.screenOnMs,
            maxGapSec = before.maxGapSec, sampleCount = before.sampleCount, lastSampleTs = before.lastSampleTs))
    }

    @Test fun rollbackAddsNoNegativeTimeAndValidTemperatureAddsOneObservation() {
        val before = session()
        val updated = SessionTransitions.accumulate(before, sample(250), false, 10_000)
        assertEquals(before.activeMs, updated.activeMs)
        assertEquals(before.screenOnMs, updated.screenOnMs)
        assertEquals(before.maxGapSec, updated.maxGapSec)
        assertEquals(800L, updated.sumTempDeciC)
        assertEquals(3, updated.tempSamples)
    }

    @Test fun closePreservesIdentityAccumulatedFactsAndExistingSnapshot() {
        val before = session()
        val closed = SessionTransitions.close(before, sample(), 1_260_000, true)
        assertEquals(4000, closed.mahDelta)
        assertEquals(70, closed.deltaSoc)
        assertEquals(275f, closed.avgTempDeciC!!, 0f)
        assertEquals(.75f, closed.screenOnRatio!!, 0f)
        assertTrue(closed.interrupted)
        assertEquals(before, closed.copy(endTs = before.endTs, endSoc = before.endSoc,
            endCounterUah = before.endCounterUah, mahDelta = before.mahDelta, deltaSoc = before.deltaSoc,
            avgTempDeciC = before.avgTempDeciC, screenOnRatio = before.screenOnRatio,
            interrupted = before.interrupted, lastSampleTs = before.lastSampleTs))
    }
}
