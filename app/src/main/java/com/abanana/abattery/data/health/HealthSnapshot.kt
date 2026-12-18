package com.abanana.abattery.data.health

import com.abanana.abattery.domain.model.BatteryCapacityRules

import com.abanana.abattery.data.db.SessionEntity
import kotlin.math.roundToInt

object HealthSnapshot {
    const val VERSION = 3
    const val MIN_DELTA_SOC = 10

    fun capacity(session: SessionEntity): Int? {
        val delta = session.deltaSoc ?: return null
        val mah = session.mahDelta ?: return null
        if (session.type != SessionEntity.TYPE_CHARGE || session.endTs == null ||
            session.interrupted || session.crossesProfileBoundary || delta !in MIN_DELTA_SOC..100 || mah <= 0) return null
        return (mah * 100f / delta).roundToInt().takeIf { it in BatteryCapacityRules.MAH_RANGE }
    }

    fun weight(session: SessionEntity): Float {
        return weightForSpan(session.deltaSoc ?: 0)
    }

    fun weightForSpan(span: Int): Float {
        return when (span) {
            in 60..100 -> 1f
            in 40..59 -> 0.85f
            in 25..39 -> 0.60f
            in 15..24 -> 0.35f
            in 10..14 -> 0.15f
            else -> 0f
        }
    }

    /** Correct legacy weights while retaining completed snapshots' capacity and design. */
    fun capture(session: SessionEntity, designMah: Int?, backfilled: Boolean, measurement: ChargeMeasurement? = null): SessionEntity {
        if (session.type != SessionEntity.TYPE_CHARGE || session.endTs == null) return session
        if (measurement != null) {
            if (!measurement.valid || session.interrupted || session.crossesProfileBoundary || session.healthPercent != null) return session
            val design = designMah?.takeIf { it in BatteryCapacityRules.MAH_RANGE }
            return session.copy(capacityEstMah = measurement.capacityMah, weight = measurement.weight,
                healthDesignMah = design, healthPercent = design?.let { measurement.capacityMah * 100f / it },
                healthEstimateVersion = VERSION, healthBackfilled = backfilled)
        }
        // Eligibility now lives in session_quality. Exclusion must never destroy an older snapshot.
        if (session.healthPercent != null && capacity(session) == null) return session
        val measuredCapacity = capacity(session) ?: return session.copy(
            capacityEstMah = null, weight = null, healthDesignMah = null, healthPercent = null,
            healthEstimateVersion = null, healthBackfilled = null,
        )
        val weight = weight(session)
        if (session.healthPercent != null) {
            if ((session.healthEstimateVersion ?: 0) >= 2) return session
            return session.copy(weight = weight, healthEstimateVersion = VERSION)
        }
        val capacity = session.capacityEstMah?.takeIf { it in BatteryCapacityRules.MAH_RANGE } ?: measuredCapacity
        if (designMah == null || designMah !in BatteryCapacityRules.MAH_RANGE) {
            return session.copy(capacityEstMah = capacity, weight = weight)
        }
        return session.copy(
            capacityEstMah = capacity,
            weight = weight,
            healthDesignMah = designMah,
            healthPercent = capacity * 100f / designMah,
            healthEstimateVersion = VERSION,
            healthBackfilled = backfilled,
        )
    }
}
