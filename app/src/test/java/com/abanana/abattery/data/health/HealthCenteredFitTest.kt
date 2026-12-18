package com.abanana.abattery.data.health

import com.abanana.abattery.domain.model.HealthPoint
import org.junit.Assert.*
import org.junit.Test

class HealthCenteredFitTest {
    private val day = 86_400_000L
    private fun point(ts: Long, capacity: Int = 4000, weight: Float = 1f, design: Int = 5000) =
        HealthPoint(ts, ts, capacity * 100f / design, capacity, design, weight, false)

    @Test fun fiveDaysIncludesBothHalfDayBoundariesAndExcludesTheNextMillisecond() {
        val half = 5 * day / 2
        val raw = listOf(point(half + 1, 5000), point(0, 4000, 0.6f),
            point(-half - 1, 3000), point(half, 4500), point(-half, 3500, 0.35f))
        val fitted = ChartAnalysis.smooth(raw, 5)
        val center = fitted.single { it.ts == 0L }
        assertEquals((3500 * 0.35 + 4000 * 0.6 + 4500) / (0.35 + 0.6 + 1) / 5000 * 100,
            center.value!!.toDouble(), 0.0001)
        assertEquals(raw.map { it.ts }.sorted(), fitted.map { it.ts })
        assertEquals(80f, raw[1].percent, 0f)
    }

    @Test fun oneDayMeansTwelveHoursOnEachSide() {
        val raw = listOf(point(0, 3000), point(day / 2, 4000), point(day / 2 + 1, 5000))
        val fitted = ChartAnalysis.smooth(raw, 1)
        assertEquals(70f, fitted.first().value!!, 0.001f)
        assertEquals(80f, fitted[1].value!!, 0.001f)
    }

    @Test fun healthTrendStaysConnectedWhenChargeRecordsAreMoreThanAWindowApart() {
        val fitted = ChartAnalysis.smooth(listOf(point(0), point(3 * day), point(9 * day)), 1)
        val segments = ChartAnalysis.segments(fitted)
        assertEquals(1, segments.size)
        assertEquals(3, segments.single().size)
    }

    @Test fun invalidMeasurementsCannotPoisonOtherWindowsOrCreateFittedPoints() {
        val invalid = listOf(point(day, weight = 0f), point(2 * day, weight = Float.NaN),
            point(3 * day, weight = Float.POSITIVE_INFINITY), point(4 * day, weight = -1f),
            point(5 * day, capacity = 0), point(6 * day, design = 0),
            point(7 * day).copy(percent = Float.NaN))
        val fitted = ChartAnalysis.smooth(invalid + point(0, 4000, 0.6f), 30)
        assertEquals(1, fitted.size)
        assertEquals(80f, fitted.single().value!!, 0.001f)
        assertTrue(ChartAnalysis.smooth(invalid, 5).isEmpty())
    }

    @Test fun capacitiesDetermineTheFitWithoutRoundingIndividualHealthValues() {
        val raw = listOf(point(0, 3999, 0.6f).copy(percent = 80f),
            point(day, 4501, 1f).copy(percent = 90f))
        val fitted = ChartAnalysis.smooth(raw, 5)
        assertEquals((3999 * 0.6 + 4501) / 1.6 / 5000 * 100,
            fitted.first().value!!.toDouble(), 0.0001)
    }

    @Test fun historicalDesignCapacitiesRemainAttachedToTheirOwnMeasurements() {
        val fitted = ChartAnalysis.smooth(listOf(point(0, 4000, 0.6f, 5000),
            point(day, 8000, 1f, 10000)), 5)
        assertEquals(80f, fitted.first().value!!, 0.001f)
    }

    @Test fun duplicateTimestampsShareTheSameFullWindow() {
        val fitted = ChartAnalysis.smooth(listOf(point(0, 3000), point(0, 5000, 0.6f)), 1)
        assertEquals(2, fitted.size)
        assertEquals(75f, fitted[0].value!!, 0.001f)
        assertEquals(fitted[0].value!!, fitted[1].value!!, 0f)
    }

    @Test fun edgesUseAvailableMeasurementsAndZeroDaysStillTurnsTheFitOff() {
        val raw = listOf(point(0, 3000), point(day, 5000, 0.6f))
        val original = raw.toList()
        val fitted = ChartAnalysis.smooth(raw, 5)
        assertEquals(75f, fitted.first().value!!, 0.001f)
        assertEquals(75f, fitted.last().value!!, 0.001f)
        assertEquals(original, raw)
        assertTrue(ChartAnalysis.smooth(raw, 0).isEmpty())
        assertTrue(ChartAnalysis.smooth(emptyList(), 5).isEmpty())
        assertEquals(ChartAnalysis.smooth(raw, 30), ChartAnalysis.smooth(raw, 50))
    }

    @Test fun tabletChargeDatesReproduceTheGapAndFiveDayWeightedEstimate() {
        val raw = listOf(point(1672644563204L, 7725, 0.15f, 8200),
            point(1672664990916L, 7186, 1f, 8200),
            point(1672756212750L, 7687, 1f, 8200),
            point(1672825260625L, 7184, 1f, 8200))
        val narrow = ChartAnalysis.smooth(raw, 1)
        assertEquals(1, ChartAnalysis.segments(narrow).size)
        assertEquals(narrow[0].value!!, narrow[1].value!!, 0f)
        val wide = ChartAnalysis.smooth(raw, 5)
        val expected = (7725 * 0.15 + 7186 + 7687 + 7184) / 3.15 / 8200 * 100
        wide.forEach { assertEquals(expected, it.value!!.toDouble(), 0.0001) }
        assertEquals(1, ChartAnalysis.segments(wide).size)
    }
}
