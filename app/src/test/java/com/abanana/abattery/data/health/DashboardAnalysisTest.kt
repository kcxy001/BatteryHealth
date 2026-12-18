package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.domain.model.HealthPoint
import com.abanana.abattery.domain.model.TimePoint
import org.junit.Assert.*
import org.junit.Test

class DashboardAnalysisTest {
    private fun session(onHours: Float, offHours: Float, mah: Int, type: Int = 1) = SessionEntity(
        id = 7, type = type, startTs = 1, endTs = 2, startSoc = 20, endSoc = 40,
        startCounterUah = null, endCounterUah = null, mahDelta = mah,
        deltaSoc = if (type == 0) 20 else -20, avgTempDeciC = 250f, screenOnRatio = null,
        sampleCount = 100, maxGapSec = 30, interrupted = false,
        screenOnMs = (onHours * 3_600_000).toLong(), activeMs = ((onHours + offHours) * 3_600_000).toLong(),
    )

    @Test fun independentUsageMixesSeparateOnAndOffDrain() {
        val fit = DrainRateFit.fit(listOf(session(2f, 1f, 850), session(1f, 3f, 550)))
        assertEquals(400f, fit.on!!, 0.01f)
        assertEquals(50f, fit.off!!, 0.01f)
    }

    @Test fun identicalMixedSessionsDoNotInventScreenOnDrain() {
        val fit = DrainRateFit.fit(listOf(session(1f, 1f, 450), session(2f, 2f, 900)))
        assertNull(fit.on)
        assertNull(fit.off)
    }

    @Test fun pureScreenOnFallbackUsesMahPerHourNotHours() {
        val fit = DrainRateFit.fit(listOf(session(2f, 0f, 800)))
        assertEquals(400f, fit.on!!, 0.01f)
        assertNull(fit.off)
    }

    @Test fun tooLittleOrInterruptedDataIsNotAnEstimate() {
        assertNull(DrainRateFit.fit(listOf(session(0.1f, 0f, 40))).on)
        assertNull(DrainRateFit.fit(listOf(session(2f, 0f, 800).copy(interrupted = true))).on)
    }

    @Test fun remainingTimeScalesWithChargeInBothChargingAndDischargingViews() {
        val full = DrainRateFit.hours(4000, 400f)!!
        assertEquals(10f, full, 0.001f)
        assertEquals(full / 2, DrainRateFit.hours(4000, 400f, 50)!!, 0.001f)
        assertEquals(0f, DrainRateFit.hours(4000, 400f, 0)!!, 0.001f)
        assertNull(DrainRateFit.hours(4000, null))
        assertNull(DrainRateFit.hours(4000, Float.NaN))
    }

    @Test fun snapshotCapturesCapacityAndKeepsItAcrossLaterDesignChanges() {
        val raw = session(1f, 0f, 800, 0)
        val snapshot = HealthSnapshot.capture(raw, 5000, true)
        assertEquals(4000, snapshot.capacityEstMah)
        assertEquals(80f, snapshot.healthPercent!!, 0.001f)
        assertEquals(true, snapshot.healthBackfilled)
        assertEquals(snapshot, HealthSnapshot.capture(snapshot, 4500, false))
        assertEquals(snapshot, HealthSnapshot.capture(snapshot, 5000, true))
    }

    @Test fun shortChargeAndMissingDesignDoNotCreateHealthPoints() {
        val raw = session(1f, 0f, 800, 0)
        assertNull(HealthSnapshot.capture(raw.copy(deltaSoc = 2), 5000, true).healthPercent)
        assertNull(HealthSnapshot.capture(raw, null, true).healthPercent)
        assertNull(HealthSnapshot.capture(raw.copy(interrupted = true), 5000, true).healthPercent)
    }

    @Test fun opacityPreservesLowWeightsExactly() {
        assertEquals(1f, ChartAnalysis.opacity(1f), 0f)
        assertEquals(0.15f, ChartAnalysis.opacity(0.15f), 0f)
        assertEquals(1f, ChartAnalysis.opacity(1.5f), 0f)
        assertEquals(0f, ChartAnalysis.opacity(Float.NaN), 0f)
    }

    @Test fun smoothingUsesActualDatesAndWeightsAndLeavesRawPointsAlone() {
        fun point(day: Int, percent: Float, weight: Float) = HealthPoint(day.toLong(), day * 86_400_000L, percent, (percent * 50).toInt(), 5000, weight, false)
        val raw = listOf(point(1, 80f, 1f), point(2, 100f, 0.15f), point(10, 60f, 1f))
        val smoothed = ChartAnalysis.smooth(raw, 3)
        assertEquals((80 + 100 * 0.15f) / 1.15f, smoothed[1].value!!, 0.001f)
        assertEquals(60f, smoothed[2].value!!, 0.001f)
        assertEquals(100f, raw[1].percent, 0f)
        assertTrue(ChartAnalysis.smooth(raw, 0).isEmpty())
        assertEquals(1, ChartAnalysis.segments(smoothed).size)
    }

    @Test fun missingReadingsAndLongPausesBreakLinesBeforeDownsampling() {
        val raw = listOf(TimePoint(0, 10f, 10), TimePoint(1, null, 10), TimePoint(2, 20f, 10), TimePoint(100, 30f, 10))
        assertEquals(3, ChartAnalysis.segments(raw).size)
    }

    @Test fun downsamplingKeepsSpikesAndEndpoints() {
        val raw = listOf(10f, 11f, 1000f, -300f, 12f, 13f).mapIndexed { i, value -> TimePoint(i.toLong(), value) }
        val result = ChartAnalysis.reduce(raw, 0, 10, 1)
        assertEquals(listOf(10f, 1000f, -300f, 13f), result.map { it.value })
    }
}
