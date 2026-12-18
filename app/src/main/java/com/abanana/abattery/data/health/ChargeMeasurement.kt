package com.abanana.abattery.data.health

import com.abanana.abattery.domain.model.BatteryCapacityRules

import com.abanana.abattery.data.db.SessionEntity
import kotlin.math.roundToInt
import org.json.JSONObject

/** A derived measurement; copying it for analysis never changes the physical session. */
data class ChargeMeasurement(
    val startTs: Long, val endTs: Long, val startSoc: Int, val endSoc: Int,
    val startCounterUah: Long, val endCounterUah: Long,
) {
    val deltaSoc: Int get() = endSoc - startSoc
    val mahDelta: Double get() = (endCounterUah - startCounterUah) / BatteryCapacityRules.UAH_PER_MAH.toDouble()
    val capacityMah: Int get() = (mahDelta * 100 / deltaSoc).roundToInt()
    val weight: Float get() = HealthSnapshot.weightForSpan(deltaSoc)
    val durationMs: Long get() = endTs - startTs
    val valid: Boolean get() = startTs >= 0 && endTs > startTs && startSoc in 0..100 && endSoc in 0..100 &&
        deltaSoc in HealthSnapshot.MIN_DELTA_SOC..100 && startCounterUah in 0..SessionQuality.MAX_COUNTER_UAH &&
        endCounterUah in 0..SessionQuality.MAX_COUNTER_UAH && mahDelta > 0 &&
        mahDelta * 100 / deltaSoc in BatteryCapacityRules.MAH_RANGE_DOUBLE

    fun isPartial(session: SessionEntity) = startTs != session.startTs || endTs != session.endTs ||
        startSoc != session.startSoc || endSoc != session.endSoc ||
        startCounterUah != session.startCounterUah || endCounterUah != session.endCounterUah

    fun toJson(): String = "{\"startTs\":$startTs,\"endTs\":$endTs,\"startSoc\":$startSoc," +
        "\"endSoc\":$endSoc,\"startCounterUah\":$startCounterUah,\"endCounterUah\":$endCounterUah," +
        "\"deltaSoc\":$deltaSoc,\"mahDelta\":$mahDelta,\"capacityMah\":$capacityMah,\"weight\":$weight}"

    /** Used only in summaries/charts; the saved historical snapshot is left intact. */
    fun project(session: SessionEntity, designMah: Int?): SessionEntity = session.copy(
        startTs = startTs, endTs = endTs, startSoc = startSoc, endSoc = endSoc,
        startCounterUah = startCounterUah, endCounterUah = endCounterUah,
        deltaSoc = deltaSoc, mahDelta = mahDelta.roundToInt(), capacityEstMah = capacityMah, weight = weight,
        healthDesignMah = designMah, healthPercent = designMah?.takeIf { it in BatteryCapacityRules.MAH_RANGE }?.let { capacityMah * 100f / it },
        healthEstimateVersion = HealthSnapshot.VERSION,
    )

    companion object {
        fun fromEvidence(evidence: String): ChargeMeasurement? = runCatching {
            val m = JSONObject(evidence).getJSONObject("measurement")
            ChargeMeasurement(m.getLong("startTs"), m.getLong("endTs"), m.getInt("startSoc"),
                m.getInt("endSoc"), m.getLong("startCounterUah"), m.getLong("endCounterUah"))
                .takeIf { it.valid }
        }.getOrNull()
    }
}
