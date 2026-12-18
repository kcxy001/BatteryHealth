package com.abanana.abattery.data.health

import com.abanana.abattery.domain.model.BatteryCapacityRules

import android.os.Build
import androidx.annotation.WorkerThread
import com.abanana.abattery.data.battery.BatteryDataSource
import com.abanana.abattery.data.db.BatteryDao
import com.abanana.abattery.data.db.DatabaseOperationGate
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionQualityEntity
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.db.BatteryProfileEntity
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Full-series quality is cached separately; historical capacity/design snapshots remain immutable. */
@Singleton
class HealthEstimator @Inject constructor(
    private val dao: BatteryDao,
    private val batteryDataSource: BatteryDataSource,
    private val profiles: ProfileRepository,
    private val gate: DatabaseOperationGate,
) {
    data class HealthState(
        val actualCapacityMah: Int? = null,
        val designCapacityMah: Int? = null,
        val healthPercent: Int? = null,
        val sessionCount: Int = 0,
        val gaugeFullMah: Int? = null,
        val updatedAtMs: Long = 0L,
        val profileId: String = "original",
        val qualitySummary: QualitySummary = QualitySummary.ACCUMULATING,
        val explanation: EstimateExplanation = EstimateExplanation(),
    )

    private val _state = MutableStateFlow(HealthState())
    val state: StateFlow<HealthState> = _state.asStateFlow()
    private val refreshMutex = Mutex()
    private val backfillScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var backfillJob: Job? = null
    private var previousInputs: HealthAggregation.Inputs? = null
    @Volatile private var fitDays: Int = 0
    fun setFitWindow(days: Int) { fitDays = days.coerceIn(0, 30) }

    private data class RefreshContext(val revision: Long, val profile: BatteryProfileEntity, val fitDays: Int)
    private data class Pass(val work: Int, val published: Boolean)

    @WorkerThread
    suspend fun refresh(newSessionId: Long? = null) = RuntimeDiagnostics.measureSuspending("health.refresh") {
        try {
            refreshMutex.withLock {
                val first = refreshPass(newSessionId)
                if (!first.published) refreshPass(newSessionId)
                if (backfillJob?.isActive != true) {
                    backfillJob = backfillScope.launch {
                        try {
                            while (isActive) {
                                val pass = refreshMutex.withLock { refreshPass(null) }
                                if (pass.work == 0 && pass.published) break
                                delay(50L)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            RuntimeDiagnostics.failure("health.backfill", error)
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            RuntimeDiagnostics.failure("health.refresh", error)
            throw error
        }
    }

    suspend fun qualityForSession(id: Long): SessionQualityEntity? = dao.sessionQuality(id)

    private suspend fun refreshPass(newSessionId: Long?): Pass {
        // Capacity fallback can perform OEM I/O; initialize it without holding either write lock.
        profiles.activeProfile()
        val context = gate.run { RefreshContext(gate.revision.value, dao.activeProfile() ?: error("profile_missing"), fitDays) }
        val design = context.profile.designCapacityMah?.takeIf { it in BatteryCapacityRules.MAH_RANGE }
            ?: if (context.profile.id == "original") originalDesignCapacityMah() else null
        val immediate = newSessionId?.let { dao.sessionById(it) }?.takeIf { it.endTs != null }
        val pending = (listOfNotNull(immediate) + dao.pendingSessionQuality(SessionQuality.VERSION, BATCH_SIZE))
            .distinctBy { it.id }
        var evaluated = 0
        for (session in pending) if (evaluate(session, context)) evaluated++
        val captured = captureBatch(newSessionId, context, design)
        return Pass(evaluated + captured, publish(context, design))
    }

    private suspend fun commit(context: RefreshContext, write: suspend () -> Boolean): Boolean = gate.run {
        if (gate.revision.value != context.revision || fitDays != context.fitDays || dao.activeProfile() != context.profile) {
            RuntimeDiagnostics.record("health.stale_discard", 0)
            false
        } else write()
    }

    private suspend fun evaluate(session: SessionEntity, context: RefreshContext): Boolean {
        val accumulator = SessionQuality.Accumulator(session)
        var afterTs = Long.MIN_VALUE
        var afterId = Long.MIN_VALUE
        while (true) {
            val page = dao.qualitySamplePage(session.id, afterTs, afterId, SAMPLE_PAGE_SIZE)
            page.forEach(accumulator::accept)
            if (page.isEmpty()) break
            afterTs = page.last().ts
            afterId = page.last().id
            if (page.size < SAMPLE_PAGE_SIZE) break
        }
        val result = accumulator.finish()
        val quality = SessionQualityEntity(
            sessionId = session.id, version = result.version, eligible = result.eligible,
            reasonCodes = result.reasonCodes, evidence = result.evidence,
            evaluatedAtMs = System.currentTimeMillis(), sampleCount = result.sampleCount,
            coverageRatio = result.coverageRatio,
        )
        return commit(context) {
            if (dao.sessionById(session.id) != session) false
            else { dao.upsertSessionQuality(quality); true }
        }
    }

    private suspend fun captureBatch(newSessionId: Long?, context: RefreshContext, design: Int?): Int {
        if (design == null) return 0
        val pending = dao.healthSnapshotsPendingBatch(context.profile.id, HealthSnapshot.MIN_DELTA_SOC,
            SessionQuality.VERSION, BATCH_SIZE)
        var written = 0
        for (session in pending) {
            // Existing complete snapshots (including excluded records) are never touched.
            val measurement = dao.sessionQuality(session.id)?.let { ChargeMeasurement.fromEvidence(it.evidence) } ?: continue
            val snapshot = HealthSnapshot.capture(session, design, session.id != newSessionId, measurement)
            if (snapshot != session && commit(context) {
                if (dao.sessionById(session.id) != session) false
                else { dao.updateSession(snapshot); true }
            }) written++
        }
        return written
    }

    private suspend fun publish(context: RefreshContext, design: Int?): Boolean {
        val profile = context.profile
        val rawSessions = dao.healthEligibleSessionsForProfile(profile.id, SessionEntity.TYPE_CHARGE,
            HealthSnapshot.MIN_DELTA_SOC, SessionQuality.VERSION, 32)
        val quality = dao.sessionQualities(rawSessions.map { it.id })
        val projected = rawSessions.mapNotNull { session ->
            quality.firstOrNull { it.sessionId == session.id }?.let { ChargeMeasurement.fromEvidence(it.evidence) }
                ?.project(session, design)
        }
        val usedIds = rawSessions.take(HealthAggregation.MAX_SESSIONS).map { it.id }.toSet()
        val sessions = projected.filter { it.id in usedIds }
        val actual = HealthAggregation.capacity(sessions)
        val now = System.currentTimeMillis()
        val anomalous = dao.anomalousQualityCount(profile.id, SessionQuality.VERSION, Long.MIN_VALUE)
        // Retention explanations use all saved headers so the moving chart boundary is never called deletion.
        val allCounts = dao.qualityCounts(profile.id, SessionEntity.TYPE_CHARGE, SessionQuality.VERSION, Long.MIN_VALUE)
        val duration = rawSessions.take(HealthAggregation.MAX_SESSIONS).sumOf { ((it.endTs ?: it.startTs) - it.startTs).coerceAtLeast(0) }
        val effective = rawSessions.take(HealthAggregation.MAX_SESSIONS).sumOf { session ->
            val coverage = quality.firstOrNull { it.sessionId == session.id }?.coverageRatio ?: 0f
            (((session.endTs ?: session.startTs) - session.startTs).coerceAtLeast(0) * coverage).toLong()
        }
        val coverage = if (duration > 0) (effective.toDouble() / duration).toFloat() else 0f
        val inputs = HealthAggregation.Inputs(profile.id, design, sessions.map { it.id }.toSet(), allCounts.total, anomalous,
            sessions.associate { it.id to (it.endTs ?: it.startTs) }, context.fitDays)
        val changes = HealthAggregation.changes(previousInputs, inputs)
        val retainedChanges = if (previousInputs == inputs) _state.value.explanation.changeReasons else changes
        val dispersion = HealthAggregation.dispersion(sessions)
        val explanation = EstimateExplanation(
            profileId = profile.id, capacitySource = profile.capacitySource,
            eligibleSampleCount = allCounts.eligible, excludedSampleCount = allCounts.excluded,
            completedSampleCount = allCounts.total, usedSampleCount = sessions.size,
            pendingSampleCount = (allCounts.total - allCounts.evaluated).coerceAtLeast(0),
            comparison = CapacityComparisons.compare(projected.mapNotNull { measured ->
                val saved = rawSessions.first { it.id == measured.id }
                val capacity = measured.capacityEstMah ?: return@mapNotNull null
                CapacityComparisons.Measurement(saved.profileId, measured.endTs ?: measured.startTs,
                    capacity, HealthSnapshot.weight(measured), saved.healthDesignMah, SessionQuality.VERSION)
            }, profile.id, design),
            minSocSpan = sessions.mapNotNull { it.deltaSoc }.minOrNull(),
            maxSocSpan = sessions.mapNotNull { it.deltaSoc }.maxOrNull(),
            effectiveDurationMs = effective, coverageRatio = coverage, dispersionRatio = dispersion,
            windowFromMs = sessions.mapNotNull { it.endTs }.minOrNull(),
            windowToMs = sessions.mapNotNull { it.endTs }.maxOrNull(),
            lastMeasurementAtMs = sessions.mapNotNull { it.endTs }.maxOrNull(),
            designCapacityMah = design, changeReasons = retainedChanges,
        )
        val result = HealthState(
            actualCapacityMah = actual, designCapacityMah = design,
            healthPercent = if (actual != null && design != null) (actual * 100f / design).roundToInt() else null,
            sessionCount = sessions.size, gaugeFullMah = readSysfsUah("charge_full")?.let { (it / BatteryCapacityRules.UAH_PER_MAH).toInt() },
            updatedAtMs = now, profileId = profile.id,
            qualitySummary = HealthAggregation.summary(sessions.size, anomalous, coverage, dispersion),
            explanation = explanation,
        )
        return commit(context) { previousInputs = inputs; _state.value = result; true }
    }

    private fun originalDesignCapacityMah(): Int? =
        readSysfsUah("charge_full_design")?.let { (it / BatteryCapacityRules.UAH_PER_MAH).toInt().takeIf { value -> value in BatteryCapacityRules.MAH_RANGE } }
            ?: batteryDataSource.designCapacityMahFallback()
            ?: DESIGN_MAH_BY_MODEL[Build.MODEL] ?: DESIGN_MAH_BY_MODEL[Build.DEVICE]

    private fun readSysfsUah(file: String): Long? = try {
        File("/sys/class/power_supply/battery/$file").readText().trim().toLongOrNull()?.takeIf { it > 0 }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { RuntimeDiagnostics.unavailable("health.sysfs"); null }

    companion object {
        private const val BATCH_SIZE = 32
        private const val SAMPLE_PAGE_SIZE = 256
        private val DESIGN_MAH_BY_MODEL = mapOf("23127PN0CC" to 4610, "23127PN0CG" to 4610, "MI 9" to 3300)
    }
}
