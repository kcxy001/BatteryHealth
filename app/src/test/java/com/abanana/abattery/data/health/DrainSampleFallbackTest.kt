package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import org.junit.Assert.*
import org.junit.Test

class DrainSampleFallbackTest {
    private fun session(id: Long = 1, end: Long = 3_600_000) = SessionEntity(
        id = id, type = SessionEntity.TYPE_DISCHARGE, startTs = 0, endTs = end,
        startSoc = 80, endSoc = 60, startCounterUah = 3_000_000, endCounterUah = 2_200_000,
        mahDelta = 800, deltaSoc = -20, avgTempDeciC = 250f, screenOnRatio = null,
        sampleCount = 121, maxGapSec = 30, interrupted = false,
        screenOnMs = end / 2, activeMs = end,
    )

    private fun samples(id: Long = 1, start: Long = 0, on: Boolean = true, rate: Int = 600,
                        minutes: Int = 30, stepMs: Long = 30_000) =
        (0..(minutes * 60_000L / stepMs).toInt()).map { n ->
            val offset = n * stepMs
            SessionSampleEntity(sessionId = id, ts = start + offset, soc = 70,
                chargeCounterUah = 3_000_000 - rate * offset / 3_600,
                currentUa = null, voltageMv = null, tempDeciC = null, screenOn = on)
        }

    @Test fun mixedSessionsWithImpossibleStandbyStillUseMeasuredScreenOnIntervals() {
        val headers = resource("phone-drain-sessions.tsv").map { row ->
            val p = row.split('\t')
            session(p[0].toLong()).copy(startTs = p[1].toLong(), endTs = p[2].toLong(),
                screenOnMs = p[3].toLong(), activeMs = p[4].toLong(), mahDelta = p[5].toInt(),
                deltaSoc = p[6].toInt(), avgTempDeciC = p[7].toFloat(), maxGapSec = p[8].toInt())
        }
        val details = resource("phone-drain-samples.tsv").map { row ->
            val p = row.split('\t')
            SessionSampleEntity(sessionId = p[0].toLong(), ts = p[1].toLong(),
                soc = p[2].takeUnless { it == "null" }?.toInt(),
                chargeCounterUah = p[3].takeUnless { it == "null" }?.toLong(),
                currentUa = null, voltageMv = null, tempDeciC = null, screenOn = p[4] == "1")
        }.groupBy { it.sessionId }
        // These eight archived mixed-session headers yield a negative standby fit.
        assertNull(DrainRateFit.fit(headers).on)
        assertNull(DrainRateFit.fit(headers).off)
        val fit = DrainRateFit.fit(headers, details)
        assertNotNull("Valid archived screen-on samples must produce endurance", fit.on)
        assertEquals(752.811f, fit.on!!, 0.1f)
        assertEquals(111.324f, fit.off!!, 0.1f)
        assertEquals(8, fit.sessions)
        assertNotNull(DrainRateFit.hours(3685, fit.on, 90))
    }

    @Test fun twentyMinutesOfContinuousScreenOnDataCanRecoverAnAmbiguousFit() {
        val fit = DrainRateFit.fit(listOf(session()), mapOf(1L to samples(minutes = 20)))
        assertEquals(600f, fit.on!!, 0.01f)
        assertNull(fit.off)
    }

    @Test fun shortFragmentsAndScreenTransitionsDoNotInventRates() {
        val short = samples(minutes = 4)
        assertNull(DrainRateFit.fit(listOf(session()), mapOf(1L to short)).on)
        val switching = samples().mapIndexed { i, s -> s.copy(screenOn = i % 2 == 0) }
        val fit = DrainRateFit.fit(listOf(session()), mapOf(1L to switching))
        assertNull(fit.on)
        assertNull(fit.off)
    }

    @Test fun largeGapsCounterResetsAndMissingCountersBreakMeasurementWindows() {
        for (invalid in listOf(
            samples().map { it.copy(ts = it.ts * 10) },
            samples().mapIndexed { i, s -> s.copy(chargeCounterUah = if (i % 5 == 0) 10_000_000 else s.chargeCounterUah) },
            samples().map { it.copy(chargeCounterUah = null) },
            samples().map { it.copy(chargeCounterUah = 3_000_000) },
        )) {
            assertNull(DrainRateFit.fit(listOf(session(end = 20_000_000)), mapOf(1L to invalid)).on)
        }
    }

    @Test fun interruptedChargingAndOutOfSessionSamplesCannotSupplyFallback() {
        for (invalid in listOf(session().copy(interrupted = true), session().copy(type = 0),
            session().copy(endTs = null), session().copy(maxGapSec = 1801))) {
            assertNull(DrainRateFit.fit(listOf(invalid), mapOf(1L to samples())).on)
        }
        assertNull(DrainRateFit.fit(listOf(session()), mapOf(1L to samples(id = 2))).on)
        assertNull(DrainRateFit.fit(listOf(session()), mapOf(1L to samples(start = 4_000_000))).on)
    }

    @Test fun validIndependentFitKeepsItsRatesEvenWhenSamplesAreAvailable() {
        val first = session().copy(screenOnMs = 7_200_000, activeMs = 10_800_000, mahDelta = 850)
        val second = session(2).copy(screenOnMs = 3_600_000, activeMs = 14_400_000, mahDelta = 550)
        val fit = DrainRateFit.fit(listOf(first, second), mapOf(1L to samples(rate = 900)))
        assertEquals(400f, fit.on!!, 0.01f)
        assertEquals(50f, fit.off!!, 0.01f)
    }

    @Test fun fullSessionQualityExclusionRetainsMeasuredLocalFallbackAndRejectsCrossBatteryData() {
        val header = session()
        val details = mapOf(1L to samples(minutes = 30))
        val fit = DrainRateFit.fit(listOf(header), details, wholeSessionIds = emptySet())
        assertEquals(600f, fit.on!!, 0.01f)
        assertTrue(fit.sampledFallback)
        assertEquals(1, fit.sessions)
        assertEquals(30 * 60_000L, fit.measuredMs)
        assertNull(DrainRateFit.fit(listOf(header.copy(crossesProfileBoundary = true)), details).on)
    }

    @Test fun samplePagesPreserveContinuousWindowsAcrossThePageBoundary() {
        val header = session()
        val readings = samples(minutes = 30)
        val streaming = DrainRateFit.SampleAccumulator()
        streaming.begin(header)
        readings.chunked(7).forEach { page -> page.forEach(streaming::accept) }
        streaming.end()
        val data = streaming.result()
        val expected = DrainRateFit.fit(listOf(header), mapOf(header.id to readings), wholeSessionIds = emptySet())
        assertEquals(expected, DrainRateFit.fit(listOf(header), wholeSessionIds = emptySet(), sampledData = data))
        assertEquals(data, streaming.result())
    }

    private fun resource(name: String): List<String> = javaClass.getResourceAsStream("/$name")!!
        .bufferedReader().use { it.readLines() }.filter { it.isNotBlank() && !it.startsWith("#") }
}
