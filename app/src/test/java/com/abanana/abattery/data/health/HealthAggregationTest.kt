package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionEntity
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class HealthAggregationTest {
    private fun charge(id: Long, profile: String = "original", delta: Int = 50, capacity: Int = 4000) = SessionEntity(
        id = id, type = 0, startTs = id, endTs = id + 1, startSoc = 100-delta, endSoc = 100,
        startCounterUah = 0, endCounterUah = capacity.toLong() * delta * 10,
        mahDelta = capacity * delta / 100, deltaSoc = delta, avgTempDeciC = 250f,
        screenOnRatio = 0f, sampleCount = 100, maxGapSec = 15, interrupted = false, profileId = profile,
    )

    @Test fun qualityAndProfileAreFilteredBeforeTakingTheLatestTen() {
        val records = (1L..30L).map { charge(it) } + (31L..40L).map { charge(it, "new") }
        val eligible = (1L..15L).toSet() + (31L..40L).toSet()
        val selected = HealthAggregation.select(records, "original", eligible)
        assertEquals((15L downTo 6L).toList(), selected.map { it.id })
        assertEquals(4000, HealthAggregation.capacity(selected))
        assertTrue(HealthAggregation.select(records, "empty_new_battery", eligible).isEmpty())
        assertNull(HealthAggregation.capacity(emptyList()))
    }

    @Test fun originalFiveWeightsStillDirectlyDetermineTheAverage() {
        val records = listOf(charge(1, delta = 60, capacity = 5000), charge(2, delta = 40, capacity = 4000),
            charge(3, delta = 25, capacity = 3600), charge(4, delta = 15, capacity = 3000), charge(5, delta = 10, capacity = 2000))
        assertEquals(((5000 + 4000 * .85 + 3600 * .6 + 3000 * .35 + 2000 * .15) / 2.95).roundToInt(),
            HealthAggregation.capacity(records))
    }

    @Test fun aRefreshTimestampAloneIsNeverAHealthChangeReason() {
        val input = HealthAggregation.Inputs("original", 4610, setOf(1, 2), 10, 1)
        assertTrue(HealthAggregation.changes(input, input.copy()).isEmpty())
        assertEquals(setOf(EstimateChangeReason.DESIGN_CAPACITY_CHANGED),
            HealthAggregation.changes(input, input.copy(designMah = 4795)))
        assertEquals(setOf(EstimateChangeReason.PROFILE_CHANGED),
            HealthAggregation.changes(input, input.copy(profileId = "new", sessionIds = emptySet())))
    }

    @Test fun actualWindowInputsDistinguishJoiningLeavingExclusionAndRetention() {
        val old = HealthAggregation.Inputs("original", 4610, (1L..10L).toSet(), 12, 1,
            measurementTimes = (1L..10L).associateWith { it * 86_400_000L }, fitDays = 5)
        val reasons = HealthAggregation.changes(old, old.copy(sessionIds = (2L..11L).toSet(), totalCompleted = 13,
            measurementTimes = (2L..11L).associateWith { it * 86_400_000L }))
        assertTrue(reasons.contains(EstimateChangeReason.NEW_VALID_MEASUREMENT))
        assertTrue(reasons.contains(EstimateChangeReason.OLDER_MEASUREMENT_LEFT_WINDOW))
        assertTrue(reasons.contains(EstimateChangeReason.CENTERED_WINDOW_UPDATED))
        assertEquals(setOf(EstimateChangeReason.ANOMALOUS_MEASUREMENT_EXCLUDED),
            HealthAggregation.changes(old, old.copy(excluded = 2)))
        assertEquals(setOf(EstimateChangeReason.RETENTION_CHANGED_AVAILABLE_DATA),
            HealthAggregation.changes(old, old.copy(totalCompleted = 11)))
    }

    @Test fun distantMeasurementsAndZeroDaysCannotClaimAnExistingCenteredWindowChanged() {
        val old = HealthAggregation.Inputs("original", 4610, setOf(1L), 1, 0,
            measurementTimes = mapOf(1L to 0L), fitDays = 5)
        val distant = old.copy(sessionIds = setOf(1L, 2L), totalCompleted = 2,
            measurementTimes = mapOf(1L to 0L, 2L to 6L * 86_400_000L))
        assertFalse(HealthAggregation.changes(old, distant).contains(EstimateChangeReason.CENTERED_WINDOW_UPDATED))
        assertFalse(HealthAggregation.changes(old, distant.copy(fitDays = 0)).contains(EstimateChangeReason.CENTERED_WINDOW_UPDATED))
    }

    @Test fun qualitativeLabelsRequireTheirDocumentedEvidence() {
        assertEquals(QualitySummary.ACCUMULATING, HealthAggregation.summary(0, 5, 0f, null))
        assertEquals(QualitySummary.FEW_SAMPLES, HealthAggregation.summary(2, 0, 1f, 0f))
        assertEquals(QualitySummary.ANOMALOUS_SAMPLES, HealthAggregation.summary(5, 1, 1f, 0f))
        assertEquals(QualitySummary.VARIABLE, HealthAggregation.summary(5, 0, 1f, .11f))
        assertEquals(QualitySummary.FEW_SAMPLES, HealthAggregation.summary(5, 0, .79f, 0f))
        assertEquals(QualitySummary.STABLE, HealthAggregation.summary(5, 0, .8f, .1f))
        assertEquals(QualitySummary.FEW_SAMPLES, HealthAggregation.summary(5, 0, 1f, Float.NaN))
        assertEquals(QualitySummary.STABLE, HealthAggregation.summary(count = 5, anomalous = 0, coverage = 1f, dispersion = 0f))
        assertEquals(0f, HealthAggregation.dispersion(listOf(charge(1), charge(2)))!!, 0f)
    }
}
