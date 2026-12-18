package com.abanana.abattery.data.health

import com.abanana.abattery.data.battery.ChargeCycleCounter
import com.abanana.abattery.data.db.SessionAppUsageEntity
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import com.abanana.abattery.data.monitor.LocalDay
import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class DeviceDataRegressionTest {
    private fun session(end: Long) = SessionEntity(
        id = 1, type = 1, startTs = 1_000, endTs = end + 1_000, startSoc = 90, endSoc = 70,
        startCounterUah = 3_600_000, endCounterUah = 2_800_000, mahDelta = 800, deltaSoc = -20,
        avgTempDeciC = 250f, screenOnRatio = null, sampleCount = 3, maxGapSec = 30, interrupted = false,
    )
    private fun sample(offset: Long, on: Boolean) = SessionSampleEntity(
        sessionId = 1, ts = offset + 1_000, soc = 80, chargeCounterUah = null,
        currentUa = null, voltageMv = null, tempDeciC = null, screenOn = on,
    )
    private fun usage(pkg: String, start: Long, end: Long) = SessionAppUsageEntity(
        sessionId = 1, packageName = pkg, startOffsetMs = start, endOffsetMs = end,
    )

    @Test fun duplicatedAndSimultaneousAppsShareOnlyTheActualScreenOnTime() {
        val time = ScreenTimeAttribution.foregroundMs(session(120_000),
            listOf(sample(0, true), sample(60_000, true), sample(120_000, false)),
            listOf(usage("a", -5_000, 120_000), usage("a", 10_000, 80_000), usage("b", 30_000, 150_000)))
        assertEquals(45_000L, time["a"])
        assertEquals(15_000L, time["b"])
        assertEquals(60_000L, time.values.sum())
    }

    @Test fun missingScreenSamplesDoNotInventApplicationCoverage() {
        assertTrue(ScreenTimeAttribution.foregroundMs(session(60_000), emptyList(),
            listOf(usage("a", 0, 60_000))).isEmpty())
    }

    @Test fun longSamplingGapUsesTheSameTenMinuteLimitAsTheCollector() {
        val time = ScreenTimeAttribution.foregroundMs(session(3_600_000),
            listOf(sample(0, true), sample(3_600_000, true)),
            listOf(usage("a", 0, 3_600_000)))
        assertEquals(600_000L, time["a"])
    }

    @Test fun gapsWithoutForegroundAppsLowerCoverageRatherThanExtendingAppTime() {
        val time = ScreenTimeAttribution.foregroundMs(session(60_000),
            listOf(sample(0, true), sample(60_000, true)), listOf(usage("a", 20_000, 40_000)))
        assertEquals(20_000L, time.values.sum())
    }

    @Test fun samplesTodayResetAtLocalMidnightBeforeEightAmInChina() {
        val zone = TimeZone.getTimeZone("Asia/Shanghai")
        val before = Instant.parse("2026-09-29T23:59:59Z").toEpochMilli()
        val after = Instant.parse("2026-09-30T00:00:01Z").toEpochMilli()
        val expected = Instant.parse("2026-09-29T16:00:00Z").toEpochMilli()
        assertEquals(expected, LocalDay.start(before, zone))
        assertEquals(expected, LocalDay.start(after, zone))
        assertEquals(Instant.parse("2026-09-30T16:00:00Z").toEpochMilli(),
            LocalDay.start(Instant.parse("2026-09-30T16:00:01Z").toEpochMilli(), zone))
    }

    @Test fun localDayHandlesDaylightSavingWithoutAssumingTwentyFourHours() {
        val zone = TimeZone.getTimeZone("America/New_York")
        val first = LocalDay.start(Instant.parse("2026-03-08T16:00:00Z").toEpochMilli(), zone)
        val second = LocalDay.start(Instant.parse("2026-03-09T16:00:00Z").toEpochMilli(), zone)
        assertEquals(23 * 3_600_000L, second - first)
    }

    @Test fun twoHalfChargesProduceOneCycleWithoutCountingDischarge() {
        var state = ChargeCycleCounter.update(ChargeCycleCounter.State(), 1_000_000, 4000)
        state = ChargeCycleCounter.update(state, 3_000_000, 4000)
        assertEquals(0, state.cycles)
        state = ChargeCycleCounter.update(state, 1_000_000, 4000)
        state = ChargeCycleCounter.update(state, 3_000_000, 4000)
        assertEquals(1, state.cycles)
        assertEquals(0L, state.accumulatedUah)
    }

    @Test fun counterResetDoesNotCreateHundredsOfCycles() {
        val state = ChargeCycleCounter.update(ChargeCycleCounter.State(1_000_000), 200_000_000, 4000)
        assertEquals(0, state.cycles)
        assertEquals(0L, state.accumulatedUah)
    }
}
