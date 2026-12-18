package com.abanana.abattery.data.health

import androidx.annotation.WorkerThread
import com.abanana.abattery.data.db.BatteryDao
import com.abanana.abattery.data.db.DatabaseOperationGate
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.profile.ProfileRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Established two-state/app fits and charge-tail forecast, scoped to the authoritative active battery. */
@Singleton
class DrainEstimator @Inject constructor(
    private val dao: BatteryDao,
    private val healthEstimator: HealthEstimator,
    private val profiles: ProfileRepository,
    private val gate: DatabaseOperationGate,
) {
    data class DrainState(
        val screenOnMahPerH: Float? = null,
        val screenOffMahPerH: Float? = null,
        val screenOnRatio: Float? = null,
        val sessionCount: Int = 0,
    )
    data class Forecast(
        val drain: DrainState = DrainState(),
        val charging: Boolean = false,
        val hoursRemaining: Float? = null,
        val hoursPerFullCharge: Float? = null,
        val screenOnHours: Float? = null,
        val remainingScreenOnHours: Float? = null,
        val standbyHours: Float? = null,
        val remainingStandbyHours: Float? = null,
        val appUsageBased: Boolean = false,
        val minutesToFull: Int? = null,
        val fullSoon: Boolean = false,
        val evidence: ForecastEvidence = ForecastEvidence(),
        val chargeEvidence: ForecastEvidence = ForecastEvidence(),
    )
    data class AppPowerStat(val packageName: String, val foregroundMs: Long, val avgMahPerH: Float,
        val fullChargeHours: Float?)

    private data class Analysis(
        val profileId: String, val capacity: Int?, val sessions: List<SessionEntity>, val atMs: Long,
        val revision: Long,
        val fullSessionIds: Set<Long>,
        val drain: DrainState, val apps: List<AppPowerStat>, val appCoverage: Float, val appSessionCount: Int,
        val measuredMs: Long, val archiveMs: Long, val fitMeasuredMs: Long, val fitArchiveMs: Long,
        val sampledFallback: Boolean,
    )
    private val analysisMutex = Mutex()
    private var cached: Analysis? = null

    @WorkerThread
    suspend fun forecast(currentSoc: Int?, charging: Boolean): Forecast {
        val profile = profiles.activeProfile()
        val health = healthEstimator.state.value
        val actualCapacity = health.actualCapacityMah.takeIf { health.profileId == profile.id }
        val analysis = analysis(profile.id, actualCapacity)
        val currentProfile = profiles.activeProfile()
        if (currentProfile.id != profile.id || gate.revision.value != analysis.revision) {
            return Forecast(charging = charging, evidence = ForecastEvidence(profileId = currentProfile.id))
        }
        val appRate = analysis.apps.takeIf { analysis.appSessionCount >= 2 && analysis.appCoverage >= 0.7f && it.isNotEmpty() }
            ?.let { apps ->
                val ms = apps.sumOf { it.foregroundMs }
                if (ms > 0) (apps.sumOf { it.avgMahPerH.toDouble() * it.foregroundMs } / ms).toFloat() else null
            }
        val drain = analysis.drain.copy(screenOnMahPerH = appRate ?: analysis.drain.screenOnMahPerH,
            sessionCount = if (appRate != null) analysis.appSessionCount else analysis.drain.sessionCount)
        val now = System.currentTimeMillis()
        val insufficient = linkedSetOf<String>()
        if (actualCapacity == null) insufficient += "capacity_accumulating"
        if (drain.screenOnMahPerH == null) insufficient += "screen_on_data_insufficient"
        if (drain.screenOffMahPerH == null) insufficient += "standby_data_insufficient"
        val validDuration = if (appRate != null) analysis.measuredMs else analysis.fitMeasuredMs
        val archiveDuration = if (appRate != null) analysis.archiveMs else analysis.fitArchiveMs
        val source = if (appRate != null) "foreground_device_drain" else if (analysis.sampledFallback) "same_state_counter_windows" else "two_state_discharge_fit"
        val evidence = ForecastEvidence(profile.id, source,
            drain.sessionCount, validDuration,
            if (archiveDuration > 0) (validDuration.toFloat() / archiveDuration).coerceIn(0f, 1f) else 0f,
            analysis.sessions.mapNotNull { it.endTs }.maxOrNull(), now, insufficient)
        val charge = if (charging) chargeRate(profile.id, now) else null
        val chargeEvidence = ForecastEvidence(profile.id, "recent_charge_counter_tail",
            if (charge?.rate != null) 1 else 0, charge?.validMs ?: 0L, charge?.coverage ?: 0f,
            charge?.latestTs, now, if (charging && charge?.rate == null) setOf("charge_tail_insufficient") else emptySet())
        if (actualCapacity == null || currentSoc == null || currentSoc !in 0..100) {
            return Forecast(drain = drain, charging = charging, evidence = evidence, chargeEvidence = chargeEvidence)
        }
        val mixed = drain.mixedMahPerH()
        val fullHours = mixed?.takeIf { it > 0f }?.let { actualCapacity / it }
        val fullSoon = charging && currentSoc >= FULL_SOON_SOC
        val minutes = if (charging && !fullSoon) charge?.rate?.takeIf { it > 0f }?.let { rate ->
            (actualCapacity * (100f - currentSoc) / 100f / rate * 60f).roundToInt().coerceIn(1, MAX_MINUTES_TO_FULL)
        } else null
        return Forecast(drain, charging, fullHours?.let { it * currentSoc / 100f }, fullHours,
            DrainRateFit.hours(actualCapacity, drain.screenOnMahPerH),
            DrainRateFit.hours(actualCapacity, drain.screenOnMahPerH, currentSoc),
            DrainRateFit.hours(actualCapacity, drain.screenOffMahPerH),
            DrainRateFit.hours(actualCapacity, drain.screenOffMahPerH, currentSoc),
            appRate != null, minutes, fullSoon, evidence, chargeEvidence)
    }

    private fun DrainState.mixedMahPerH(): Float? {
        val on = screenOnMahPerH ?: return null
        val off = screenOffMahPerH ?: return null
        val ratio = screenOnRatio ?: 0.5f
        return on * ratio + off * (1f - ratio)
    }

    private suspend fun analysis(profileId: String, capacity: Int?): Analysis = analysisMutex.withLock {
        val revision = gate.revision.value
        val sessions = dao.drainEligibleSessionsForProfile(profileId, SessionEntity.TYPE_DISCHARGE, MIN_DELTA_SOC, APP_POWER_SESSIONS)
        val now = System.currentTimeMillis()
        val fitting = sessions.take(MAX_SESSIONS)
        // A bad full-session counter delta must not enter the whole-session regression.
        // Valid local app windows remain available under the original 90-second rule.
        val fullSessionIds = fitting.mapNotNull { session ->
            dao.sessionQuality(session.id)?.takeIf { it.version == SessionQuality.VERSION &&
                it.reasonCodes == SessionQualityReason.NOT_CHARGE.code }?.let { session.id }
        }.toSet()
        cached?.takeIf { it.profileId == profileId && it.capacity == capacity && it.sessions == sessions &&
            it.revision == revision && it.fullSessionIds == fullSessionIds && now - it.atMs in 0 until CACHE_MS }?.let { return@withLock it }
        val preliminary = DrainRateFit.fit(fitting, wholeSessionIds = fullSessionIds)
        val accumulator = AppDrainAttribution.Accumulator()
        val fallback = DrainRateFit.SampleAccumulator()
        val needsFallback = preliminary.on == null || preliminary.off == null
        for (session in sessions) {
            val app = accumulator.begin(session, dao.appUsages(session.id))
            val fitThisSession = needsFallback && session in fitting
            if (fitThisSession) fallback.begin(session)
            var afterTs = Long.MIN_VALUE
            var afterId = Long.MIN_VALUE
            while (true) {
                val page = dao.qualitySamplePage(session.id, afterTs, afterId, SAMPLE_PAGE_SIZE)
                for (reading in page) {
                    app.accept(reading)
                    if (fitThisSession) fallback.accept(reading)
                }
                if (page.isEmpty()) break
                afterTs = page.last().ts
                afterId = page.last().id
                if (page.size < SAMPLE_PAGE_SIZE) break
            }
            if (fitThisSession) fallback.end()
        }
        val rates = if (needsFallback) DrainRateFit.fit(fitting, wholeSessionIds = fullSessionIds,
            sampledData = fallback.result()) else preliminary
        val attributed = accumulator.finish()
        val apps = attributed.apps.map { AppPowerStat(it.packageName, it.foregroundMs, it.avgMahPerH, capacity?.let { mah -> mah / it.avgMahPerH }) }
        Analysis(profileId, capacity, sessions, now, revision, fullSessionIds, DrainState(rates.on, rates.off, rates.onRatio, rates.sessions),
            apps, attributed.coverage, attributed.sessionCount, accumulator.screenOnMs,
            sessions.sumOf { it.screenOnMs.coerceAtLeast(0L) }, rates.measuredMs,
            fitting.sumOf { ((it.endTs ?: it.startTs)-it.startTs).coerceAtLeast(0L) }, rates.sampledFallback).also { cached = it }
    }

    private data class ChargeRate(val rate: Float?, val validMs: Long, val coverage: Float, val latestTs: Long?)
    private suspend fun chargeRate(profileId: String, now: Long): ChargeRate? {
        val open = dao.openSession(SessionEntity.TYPE_CHARGE)?.takeIf { it.profileId == profileId && !it.crossesProfileBoundary } ?: return null
        val samples = dao.recentSessionSamples(open.id, CHARGE_RATE_SAMPLES)
            .takeWhile { it.ts >= now - CHARGE_RATE_WINDOW_MS }.reversed()
        val rate = ChargeTailAnalysis.analyze(samples)
        return ChargeRate(rate.rateMahPerH, rate.validMs, rate.coverageRatio, samples.lastOrNull()?.ts)
    }

    @WorkerThread
    suspend fun appPowerAttribution(): List<AppPowerStat> {
        val profile = profiles.activeProfile()
        val health = healthEstimator.state.value
        val result = analysis(profile.id, health.actualCapacityMah.takeIf { health.profileId == profile.id })
        return if (profiles.activeProfile().id == profile.id && gate.revision.value == result.revision) result.apps else emptyList()
    }

    private companion object {
        const val MIN_DELTA_SOC = 5
        const val MAX_SESSIONS = 10
        const val FULL_SOON_SOC = 99
        const val CHARGE_RATE_SAMPLES = 40
        const val CHARGE_RATE_WINDOW_MS = 10L * 60 * 1000
        const val MAX_MINUTES_TO_FULL = 24 * 60
        const val APP_POWER_SESSIONS = 20
        const val CACHE_MS = 30_000L
        const val SAMPLE_PAGE_SIZE = 256
    }
}

/** Rejects an anomalous tail instead of hiding an internal reset behind plausible endpoints. */
object ChargeTailAnalysis {
    data class Result(val rateMahPerH: Float?, val validMs: Long, val coverageRatio: Float)
    fun analyze(samples: List<com.abanana.abattery.data.db.SessionSampleEntity>): Result {
        if (samples.size < 2) return Result(null, 0L, 0f)
        val sorted = samples.sortedBy { it.ts }
        val duration = sorted.last().ts - sorted.first().ts
        if (duration <= 0) return Result(null, 0L, 0f)
        var validMs = 0L
        var mah = 0.0
        for (index in 1 until sorted.size) {
            val a = sorted[index - 1]; val b = sorted[index]
            val elapsed = b.ts - a.ts
            val first = a.chargeCounterUah; val last = b.chargeCounterUah
            if (first == null || last == null || elapsed !in 1..300_000L ||
                first !in 0..SessionQuality.MAX_COUNTER_UAH || last !in 0..SessionQuality.MAX_COUNTER_UAH) {
                return Result(null, validMs, validMs.toFloat() / duration)
            }
            val delta = last - first
            if (delta < -SessionQuality.REVERSE_TOLERANCE_UAH ||
                abs(delta.toDouble()) > maxOf(SessionQuality.REVERSE_TOLERANCE_UAH.toDouble(),
                    SessionQuality.MAX_COUNTER_RATE_UAH_PER_HOUR.toDouble() * elapsed / 3_600_000L)) {
                return Result(null, validMs, validMs.toFloat() / duration)
            }
            mah += delta / 1000.0
            validMs += elapsed
        }
        val rate = (mah * 3_600_000.0 / validMs).toFloat().takeIf { it.isFinite() && it > 0f && it < 30_000f }
        return Result(rate, validMs, validMs.toFloat() / duration)
    }
}
