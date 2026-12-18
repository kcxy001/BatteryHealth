package com.abanana.abattery.data.monitor

import com.abanana.abattery.data.db.BatterySampleEntity
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.health.ScreenTimeAttribution
import com.abanana.abattery.domain.model.BatteryCapacityRules

/** Pure transformations of physical readings; persistence and profile boundaries stay with the caller. */
internal object SessionTransitions {
    fun accumulate(session: SessionEntity, sample: BatterySampleEntity, screenOn: Boolean, now: Long): SessionEntity {
        val elapsed = (now - session.lastSampleTs).coerceAtLeast(0L)
        val trackedMs = elapsed.coerceAtMost(ScreenTimeAttribution.MAX_TRACKED_GAP_MS)
        return session.copy(
            sampleCount = session.sampleCount + 1,
            sumTempDeciC = session.sumTempDeciC + (sample.tempDeciC ?: 0),
            tempSamples = session.tempSamples + if (sample.tempDeciC != null) 1 else 0,
            screenOnMs = session.screenOnMs + if (screenOn) trackedMs else 0L,
            activeMs = session.activeMs + trackedMs,
            maxGapSec = maxOf(session.maxGapSec, (elapsed / 1000L).toInt()),
            lastSampleTs = now,
        )
    }

    fun close(session: SessionEntity, sample: BatterySampleEntity, now: Long, interrupted: Boolean): SessionEntity =
        session.copy(
            endTs = now,
            endSoc = sample.soc,
            endCounterUah = sample.chargeCounterUah,
            mahDelta = deltaMah(session.type, session.startCounterUah, sample.chargeCounterUah),
            deltaSoc = if (sample.soc != null && session.startSoc != null) sample.soc - session.startSoc else null,
            avgTempDeciC = if (session.tempSamples > 0) session.sumTempDeciC.toFloat() / session.tempSamples else null,
            screenOnRatio = if (session.activeMs > 0) session.screenOnMs.toFloat() / session.activeMs else null,
            interrupted = interrupted,
            lastSampleTs = now,
        )

    fun deltaMah(type: Int, startUah: Long?, endUah: Long?): Int? {
        if (startUah == null || endUah == null) return null
        val deltaUah = if (type == SessionEntity.TYPE_CHARGE) endUah - startUah else startUah - endUah
        // Keep the exclusive upper bound: counter resets must not become a plausible full battery.
        if (deltaUah !in 0 until BatteryCapacityRules.MAX_MAH * BatteryCapacityRules.UAH_PER_MAH) return null
        return (deltaUah / BatteryCapacityRules.UAH_PER_MAH).toInt()
    }
}
