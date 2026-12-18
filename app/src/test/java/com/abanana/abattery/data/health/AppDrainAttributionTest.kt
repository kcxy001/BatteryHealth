package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionAppUsageEntity
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import org.junit.Assert.*
import org.junit.Test

class AppDrainAttributionTest {
    private fun session(end: Long = 3_600_000L, gap: Int = 30) = SessionEntity(
        id = 1, type = 1, startTs = 0, endTs = end, startSoc = 90, endSoc = 70,
        startCounterUah = 7_000_000, endCounterUah = 5_500_000, mahDelta = 1500,
        deltaSoc = -20, avgTempDeciC = 400f, screenOnRatio = 1f,
        sampleCount = 121, maxGapSec = gap, interrupted = false,
        screenOnMs = end, activeMs = end,
    )
    private fun sample(ts: Long, counter: Long, on: Boolean = true) = SessionSampleEntity(
        sessionId = 1, ts = ts, soc = 70, chargeCounterUah = counter,
        currentUa = null, voltageMv = null, tempDeciC = null, screenOn = on,
    )
    private fun usage(app: String, start: Long, end: Long) = SessionAppUsageEntity(
        sessionId = 1, packageName = app, startOffsetMs = start, endOffsetMs = end,
    )
    private fun analyze(s: SessionEntity, samples: List<SessionSampleEntity>, usages: List<SessionAppUsageEntity>) =
        AppDrainAttribution.analyze(listOf(s), mapOf(1L to samples), mapOf(1L to usages))

    @Test fun differentWorkloadsInsideOneSessionKeepTheirDifferentMeasuredRates() {
        val samples = (0..120).map { n ->
            val used = if (n <= 60) n * 30_000L else 1_800_000L + (n - 60) * 5_000L
            sample(n * 30_000L, 7_000_000L - used)
        }
        val result = analyze(session(), samples,
            listOf(usage("game", 0, 1_800_000), usage("video", 1_800_000, 3_600_000)))
        assertEquals(3600f, result.apps.single { it.packageName == "game" }.avgMahPerH, 0.01f)
        assertEquals(600f, result.apps.single { it.packageName == "video" }.avgMahPerH, 0.01f)
        assertEquals(1f, result.coverage, 0.00001f)
    }

    @Test fun longIdleGapDoesNotDiscardTheValidGamingPeriodOrBridgeMissingEnergy() {
        val start = (0..60).map { n -> sample(n * 30_000L, 7_000_000L - n * 5_000) }
        val afterGap = (0..60).map { n -> sample(21_600_000L + n * 30_000L, 6_000_000L - n * 30_000) }
        val result = analyze(session(23_400_000, 19_800), start + afterGap,
            listOf(usage("video", 0, 1_800_000), usage("game", 21_600_000, 23_400_000)))
        assertEquals(3600f, result.apps.single { it.packageName == "game" }.avgMahPerH, 0.01f)
        assertEquals(600f, result.apps.single { it.packageName == "video" }.avgMahPerH, 0.01f)
        assertEquals(3_600_000L, result.apps.sumOf { it.foregroundMs })
    }

    @Test fun duplicateAndSimultaneousAppsShareMeasuredChargeWithoutDoubleCounting() {
        val samples = (0..120).map { n -> sample(n * 30_000L, 7_000_000L - n * 10_000) }
        val result = analyze(session(), samples,
            listOf(usage("a", 0, 3_600_000), usage("a", 0, 3_600_000), usage("b", 0, 3_600_000)))
        assertEquals(3_600_000L, result.apps.sumOf { it.foregroundMs })
        assertTrue(result.apps.all { it.avgMahPerH == 1200f })
    }

    @Test fun missingCountersOrSparseSamplesCannotFallBackToAnIdenticalSessionAverage() {
        val usages = listOf(usage("game", 0, 3_600_000))
        assertTrue(analyze(session(), listOf(sample(0, 7_000_000), sample(3_600_000, 5_500_000)), usages).apps.isEmpty())
        val missing = (0..120).map { sample(it * 30_000L, 7_000_000).copy(chargeCounterUah = null) }
        assertTrue(analyze(session(), missing, usages).apps.isEmpty())
    }

    @Test fun interruptedChargingAndWrongSessionSamplesCannotSupplyAppRates() {
        val samples = (0..120).map { n -> sample(n * 30_000L, 7_000_000L - n * 10_000) }
        val usages = listOf(usage("game", 0, 3_600_000))
        for (s in listOf(session().copy(interrupted = true), session().copy(type = 0), session().copy(endTs = null))) {
            assertTrue(analyze(s, samples, usages).apps.isEmpty())
        }
        assertTrue(analyze(session(), samples.map { it.copy(sessionId = 2) }, usages).apps.isEmpty())
    }

    @Test fun twentyMinutesOfMeasuredForegroundTimeAreRequiredForEachApp() {
        val samples = (0..120).map { n -> sample(n * 30_000L, 7_000_000L - n * 10_000) }
        assertTrue(analyze(session(), samples, listOf(usage("short", 0, 19 * 60_000))).apps.isEmpty())
        assertEquals(1, analyze(session(), samples, listOf(usage("enough", 0, 20 * 60_000))).apps.size)
    }

    @Test fun streamedSamplePagesKeepCrossPagePairsAndSimultaneousAppShares() {
        val readings = (0..120).map { n -> sample(n * 30_000L, 7_000_000L - n * 10_000) }
        val usages = listOf(usage("a", 0, 3_600_000), usage("a", 0, 3_600_000), usage("b", 0, 3_600_000))
        val accumulator = AppDrainAttribution.Accumulator()
        val one = accumulator.begin(session(), usages)
        readings.chunked(7).forEach { page -> page.forEach(one::accept) }
        val actual = accumulator.finish()
        assertEquals(3_600_000L, actual.apps.sumOf { it.foregroundMs })
        assertTrue(actual.apps.all { it.avgMahPerH == 1200f })
        assertEquals(1, actual.sessionCount)
        assertEquals(1f, actual.coverage, 0f)
        assertEquals(analyze(session(), readings, usages), actual)
    }

    @Test fun aConfiguredLongSamplingIntervalNeverExpandsTheNinetySecondGate() {
        val sparse = (0..30).map { n -> sample(n * 120_000L, 7_000_000L - n * 40_000) }
        val result = analyze(session(gap = 120), sparse, listOf(usage("app", 0, 3_600_000)))
        assertTrue(result.apps.isEmpty())
        assertEquals(0f, result.coverage, 0f)
    }

    @Test fun archivedTabletGamingPeriodRemainsVisibleDespiteTheLongIdleGap() {
        val headers = resource("sessions").map { row ->
            val p = row.split('\t')
            session().copy(id = p[0].toLong(), startTs = p[1].toLong(), endTs = p[2].toLong(),
                mahDelta = p[3].toInt(), deltaSoc = p[4].toInt(), screenOnMs = p[5].toLong(),
                activeMs = p[6].toLong(), maxGapSec = p[7].toInt())
        }
        val samples = resource("samples").map { row ->
            val p = row.split('\t')
            sample(p[1].toLong(), 0).copy(sessionId = p[0].toLong(),
                soc = p[2].takeUnless { it == "null" }?.toInt(),
                chargeCounterUah = p[3].takeUnless { it == "null" }?.toLong(),
                screenOn = p[4] == "1", tempDeciC = p[5].takeUnless { it == "null" }?.toInt())
        }.groupBy { it.sessionId }
        val usages = resource("usages").map { row ->
            val p = row.split('\t')
            usage(p[1], p[2].toLong(), p[3].toLong()).copy(sessionId = p[0].toLong())
        }.groupBy { it.sessionId }
        val result = AppDrainAttribution.analyze(headers, samples, usages)
        val game = result.apps.single { it.packageName == "game" }
        val video = result.apps.single { it.packageName == "video" }
        assertTrue("Measured gaming must exceed video drain", game.avgMahPerH > video.avgMahPerH * 2)
        val hot = AppDrainAttribution.analyze(headers.filter { it.id == 11L }, samples, usages)
            .apps.single { it.packageName == "game" }
        assertTrue("The high-load session must not be discarded", hot.avgMahPerH > 3000f)
        assertTrue(result.sessionCount > 2)
    }

    private fun resource(kind: String) = javaClass.getResourceAsStream("/tablet-app-drain-$kind.tsv")!!
        .bufferedReader().use { it.readLines() }.filter { it.isNotBlank() }
}
