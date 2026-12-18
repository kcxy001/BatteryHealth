package com.abanana.abattery.data.health

import com.abanana.abattery.domain.model.BatteryCapacityRules

import com.abanana.abattery.data.db.SessionEntity
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class QualitySummary { ACCUMULATING, FEW_SAMPLES, ANOMALOUS_SAMPLES, VARIABLE, STABLE }
enum class EstimateChangeReason {
    NEW_VALID_MEASUREMENT, OLDER_MEASUREMENT_LEFT_WINDOW, ANOMALOUS_MEASUREMENT_EXCLUDED,
    DESIGN_CAPACITY_CHANGED, PROFILE_CHANGED, RETENTION_CHANGED_AVAILABLE_DATA,
    CENTERED_WINDOW_UPDATED,
}

data class EstimateExplanation(
    val profileId: String = "original",
    val source: String = "charge_counter_soc",
    val capacitySource: String = "unknown",
    val eligibleSampleCount: Int = 0,
    val excludedSampleCount: Int = 0,
    val pendingSampleCount: Int = 0,
    val minSocSpan: Int? = null,
    val maxSocSpan: Int? = null,
    val effectiveDurationMs: Long = 0L,
    val coverageRatio: Float = 0f,
    /** Population coefficient of variation of measured capacities, not an accuracy/confidence promise. */
    val dispersionRatio: Float? = null,
    val windowFromMs: Long? = null,
    val windowToMs: Long? = null,
    val lastMeasurementAtMs: Long? = null,
    val designCapacityMah: Int? = null,
    val changeReasons: Set<EstimateChangeReason> = emptySet(),
    val completedSampleCount: Int = 0,
    val usedSampleCount: Int = 0,
    val comparison: CapacityComparison = CapacityComparison(),
)

/** Selection and evidence comparison are pure so profile/window regressions do not depend on Android. */
object HealthAggregation {
    const val MAX_SESSIONS = 10

    fun select(sessions: List<SessionEntity>, profileId: String, eligibleSessionIds: Set<Long>): List<SessionEntity> =
        sessions.asSequence().filter { it.profileId == profileId && it.id in eligibleSessionIds &&
            !it.crossesProfileBoundary && HealthSnapshot.capacity(it) != null }
            .sortedWith(compareByDescending<SessionEntity> { it.startTs }.thenByDescending { it.id })
            .take(MAX_SESSIONS).toList()

    fun capacity(sessions: List<SessionEntity>): Int? {
        var weighted = 0.0
        var weights = 0.0
        for (session in sessions) {
            val value = session.capacityEstMah?.takeIf { it in BatteryCapacityRules.MAH_RANGE } ?: HealthSnapshot.capacity(session) ?: continue
            val weight = HealthSnapshot.weight(session)
            if (weight <= 0f) continue
            weighted += value * weight.toDouble()
            weights += weight
        }
        return if (weights > 0.0) (weighted / weights).roundToInt() else null
    }

    fun dispersion(sessions: List<SessionEntity>): Float? {
        val values = sessions.mapNotNull { it.capacityEstMah?.takeIf { value -> value in BatteryCapacityRules.MAH_RANGE }
            ?: HealthSnapshot.capacity(it) }.map { it.toDouble() }
        if (values.isEmpty()) return null
        val mean = values.average()
        return (sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size) / mean).toFloat()
    }

    fun summary(count: Int, anomalous: Int, coverage: Float, dispersion: Float?): QualitySummary = when {
        count == 0 -> QualitySummary.ACCUMULATING
        anomalous > 0 -> QualitySummary.ANOMALOUS_SAMPLES
        count < 3 -> QualitySummary.FEW_SAMPLES
        dispersion != null && dispersion.isFinite() && dispersion > 0.10f -> QualitySummary.VARIABLE
        count >= 5 && coverage >= 0.80f && dispersion != null && dispersion.isFinite() && dispersion >= 0f -> QualitySummary.STABLE
        else -> QualitySummary.FEW_SAMPLES
    }

    data class Inputs(
        val profileId: String,
        val designMah: Int?,
        val sessionIds: Set<Long>,
        val totalCompleted: Int,
        val excluded: Int,
        val measurementTimes: Map<Long, Long> = emptyMap(),
        val fitDays: Int = 0,
    )

    fun changes(previous: Inputs?, current: Inputs): Set<EstimateChangeReason> {
        if (previous == null) return emptySet()
        if (previous.profileId != current.profileId) return setOf(EstimateChangeReason.PROFILE_CHANGED)
        val result = linkedSetOf<EstimateChangeReason>()
        if (previous.designMah != current.designMah) result += EstimateChangeReason.DESIGN_CAPACITY_CHANGED
        val added = current.sessionIds - previous.sessionIds
        val removed = previous.sessionIds - current.sessionIds
        if (added.isNotEmpty()) {
            result += EstimateChangeReason.NEW_VALID_MEASUREMENT
            val halfWindow = current.fitDays.coerceIn(0, 30) * 86_400_000L / 2
            if (halfWindow > 0 && added.any { id ->
                current.measurementTimes[id]?.let { addedAt -> previous.measurementTimes.values.any {
                    kotlin.math.abs(it - addedAt) <= halfWindow
                } } == true
            }) result += EstimateChangeReason.CENTERED_WINDOW_UPDATED
            if (removed.isNotEmpty() && current.totalCompleted >= previous.totalCompleted) {
                result += EstimateChangeReason.OLDER_MEASUREMENT_LEFT_WINDOW
            }
        }
        if (current.excluded > previous.excluded) result += EstimateChangeReason.ANOMALOUS_MEASUREMENT_EXCLUDED
        if (current.totalCompleted < previous.totalCompleted) result += EstimateChangeReason.RETENTION_CHANGED_AVAILABLE_DATA
        return result
    }
}

/** Sources/coverage for forecasts are exposed without replacing the established fit and fallback rules. */
data class ForecastEvidence(
    val profileId: String = "original",
    val source: String = "accumulating",
    val validSessionCount: Int = 0,
    val validDurationMs: Long = 0L,
    val coverageRatio: Float = 0f,
    val latestMeasurementAtMs: Long? = null,
    val updatedAtMs: Long = 0L,
    val insufficientReasons: Set<String> = emptySet(),
)
