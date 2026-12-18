package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionSampleEntity
import kotlin.math.abs

/** Streaming segmentation, independent of the unreliable stored instantaneous-current sign. */
object ChargeSegmentAnalysis {
    // A slow net drain is possible while plugged in. Larger reverse rates remain discontinuities.
    const val MAX_NET_DRAIN_UAH_PER_HOUR = 5_000_000L
    private const val MAX_SAVED_SEGMENTS = 16

    fun validReading(s: SessionSampleEntity) = s.soc != null && s.soc in 0..100 &&
        s.chargeCounterUah != null && s.chargeCounterUah in 0..SessionQuality.MAX_COUNTER_UAH

    fun smoothNetDrain(a: SessionSampleEntity, b: SessionSampleEntity): Boolean {
        if (!validReading(a) || !validReading(b)) return false
        val elapsed = b.ts - a.ts
        val delta = b.chargeCounterUah!! - a.chargeCounterUah!!
        return elapsed > 0 && delta < 0 && b.soc!! <= a.soc!! + 1 &&
            -delta <= maxOf(SessionQuality.REVERSE_TOLERANCE_UAH.toDouble(),
                MAX_NET_DRAIN_UAH_PER_HOUR.toDouble() * elapsed / 3_600_000)
    }

    class Accumulator {
        private var previous: SessionSampleEntity? = null
        private var start: SessionSampleEntity? = null
        private var peak: SessionSampleEntity? = null
        private var last: SessionSampleEntity? = null
        var selected: ChargeMeasurement? = null
            private set
        var validSegmentCount: Int = 0
            private set
        var netDischargeIntervals: Int = 0
            private set
        val segments = mutableListOf<ChargeMeasurement>()

        fun accept(b: SessionSampleEntity) {
            val a = previous
            if (a != null && a.ts == b.ts && a.soc == b.soc && a.chargeCounterUah == b.chargeCounterUah) return
            previous = b
            if (!validReading(b)) { flush(); start = null; peak = null; return }
            if (a == null || !validReading(a)) { begin(b); return }
            val elapsed = b.ts - a.ts
            val delta = b.chargeCounterUah!! - a.chargeCounterUah!!
            val drain = smoothNetDrain(a, b)
            val rateLimit = maxOf(SessionQuality.REVERSE_TOLERANCE_UAH.toDouble(),
                SessionQuality.MAX_COUNTER_RATE_UAH_PER_HOUR.toDouble() * elapsed / 3_600_000)
            val discontinuity = elapsed <= 0 || elapsed > SessionQuality.MAX_HEALTH_GAP_MS ||
                abs(delta.toDouble()) > rateLimit || (delta < -SessionQuality.REVERSE_TOLERANCE_UAH && !drain) ||
                abs(b.soc!! - a.soc!!) > 1 + elapsed / 10_000 ||
                (b.soc < a.soc - 1 && !drain)
            if (discontinuity) { flush(); begin(b); return }
            if (delta < 0 && drain) netDischargeIntervals++
            val high = peak
            // Cumulative drawdown also catches a long decline made of individually tiny steps.
            if (high == null || b.chargeCounterUah < high.chargeCounterUah!! - SessionQuality.REVERSE_TOLERANCE_UAH ||
                b.soc < high.soc!! - 1) {
                flush(high); begin(b); return
            }
            if (b.chargeCounterUah >= high.chargeCounterUah && b.soc >= high.soc) peak = b
            last = b
        }

        private fun begin(s: SessionSampleEntity) { start = s; peak = s; last = s }

        private fun flush(endpoint: SessionSampleEntity? = last) {
            val a = start ?: return
            val b = endpoint ?: return
            if (a.soc == null || b.soc == null || a.chargeCounterUah == null || b.chargeCounterUah == null) return
            var m = ChargeMeasurement(a.ts, b.ts, a.soc, b.soc, a.chargeCounterUah, b.chargeCounterUah)
            // Retain a qualified peak if an allowed rounding step at the end
            // would otherwise move a ten-point span just below the threshold.
            if (!m.valid) {
                val high = peak ?: return
                m = ChargeMeasurement(a.ts, high.ts, a.soc, high.soc!!, a.chargeCounterUah, high.chargeCounterUah!!)
                if (!m.valid) return
            }
            validSegmentCount++
            if (segments.size < MAX_SAVED_SEGMENTS) segments += m
            val old = selected
            if (old == null || m.deltaSoc > old.deltaSoc ||
                (m.deltaSoc == old.deltaSoc && m.durationMs > old.durationMs)) selected = m
        }

        fun finish(): ChargeMeasurement? { flush(); start = null; peak = null; last = null; return selected }
    }
}
