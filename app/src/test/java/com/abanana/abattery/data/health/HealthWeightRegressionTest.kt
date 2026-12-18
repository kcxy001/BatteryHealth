package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionEntity
import org.junit.Assert.*
import org.junit.Test

class HealthWeightRegressionTest {
    private fun charge(delta: Int) = SessionEntity(
        id = 20, type = SessionEntity.TYPE_CHARGE, startTs = 1, endTs = 2,
        startSoc = 100 - delta, endSoc = 100, startCounterUah = 2_480_000,
        endCounterUah = 3_574_000, mahDelta = 1094, deltaSoc = delta,
        avgTempDeciC = 362.63965f, screenOnRatio = 0.99671793f,
        sampleCount = 333, maxGapSec = 15, interrupted = false,
    )

    @Test fun everySocBoundaryUsesTheOriginalFiveBands() {
        val cases = mapOf(0 to 0f, 5 to 0f, 9 to 0f, 10 to 0.15f, 14 to 0.15f,
            15 to 0.35f, 24 to 0.35f, 25 to 0.60f, 39 to 0.60f,
            40 to 0.85f, 59 to 0.85f, 60 to 1f, 100 to 1f)
        for ((delta, expected) in cases) {
            assertEquals("delta=$delta", expected, HealthSnapshot.weight(charge(delta)), 0.00001f)
        }
    }

    @Test fun archivedChargeHasWeightAndOpacityPointSix() {
        val snapshot = HealthSnapshot.capture(charge(29), 4610, false)
        assertEquals(0.60f, snapshot.weight!!, 0.00001f)
        assertEquals(0.60f, ChartAnalysis.opacity(snapshot.weight!!), 0.00001f)
        assertEquals(3772, snapshot.capacityEstMah)
    }

    @Test fun tableWeightsAreNotChangedByUnspecifiedTemperatureOrScreenModifiers() {
        val raw = charge(60)
        for (temperature in listOf(null, 50f, 250f, 420f, 460f)) {
            assertEquals(1f, HealthSnapshot.weight(raw.copy(avgTempDeciC = temperature)), 0f)
        }
    }

    @Test fun existingSnapshotRepairsWeightWithoutRewritingItsCapacityOrDesign() {
        val legacy = charge(29).copy(weight = 1.5f, capacityEstMah = 3772,
            healthDesignMah = 4610, healthPercent = 81.82213f,
            healthEstimateVersion = 1, healthBackfilled = false)
        val corrected = HealthSnapshot.capture(legacy, 5000, true)
        assertEquals(0.60f, corrected.weight!!, 0.00001f)
        assertEquals(legacy.capacityEstMah, corrected.capacityEstMah)
        assertEquals(legacy.healthDesignMah, corrected.healthDesignMah)
        assertEquals(legacy.healthPercent, corrected.healthPercent)
        assertEquals(legacy.healthBackfilled, corrected.healthBackfilled)
        assertEquals(HealthSnapshot.VERSION, corrected.healthEstimateVersion)
        assertEquals(corrected, HealthSnapshot.capture(corrected, 4500, false))
        assertEquals(legacy, corrected.copy(weight = legacy.weight,
            healthEstimateVersion = legacy.healthEstimateVersion))
    }

    @Test fun legacyEstimateWithoutHealthSnapshotCannotKeepItsOldWeight() {
        val legacy = charge(29).copy(weight = 1.5f, capacityEstMah = 3772)
        val corrected = HealthSnapshot.capture(legacy, 4610, true)
        assertEquals(0.60f, corrected.weight!!, 0.00001f)
        assertEquals(HealthSnapshot.VERSION, corrected.healthEstimateVersion)
    }

    @Test fun chargesBelowTenPercentPreserveOlderSnapshotsButCannotContributeAgain() {
        val legacy = charge(9).copy(weight = 0.5f, capacityEstMah = 4000,
            healthDesignMah = 4610, healthPercent = 86.7679f,
            healthEstimateVersion = 1, healthBackfilled = true)
        val corrected = HealthSnapshot.capture(legacy, 4610, false)
        assertEquals(legacy, corrected)
        assertNull(HealthSnapshot.capacity(charge(9)))
        assertNotNull(HealthSnapshot.capacity(charge(10)))
    }

    @Test fun interruptedAndOpenRecordsCannotAcquireAHealthEstimate() {
        assertNull(HealthSnapshot.capture(charge(60).copy(interrupted = true), 4610, true).healthPercent)
        assertNull(HealthSnapshot.capture(charge(60).copy(endTs = null), 4610, true).healthPercent)
    }
}
