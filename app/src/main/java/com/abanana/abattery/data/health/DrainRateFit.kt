package com.abanana.abattery.data.health

import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import kotlin.math.abs

/** Separate screen-on/off using independent sessions or measured same-state counter windows. */
object DrainRateFit {
    data class Rates(val on: Float?, val off: Float?, val onRatio: Float?, val sessions: Int,
        val measuredMs: Long = 0L, val sampledFallback: Boolean = false)
    private const val MIN_STATE_HOURS = 1.0 / 3.0
    private const val MIN_WINDOW_MS = 5 * 60_000L
    private const val MAX_ON_GAP_MS = 90_000L
    private const val MAX_OFF_GAP_MS = 300_000L
    private const val MAX_COUNTER_RATE_UAH_PER_HOUR = 30_000_000L

    fun fit(
        sessions: List<SessionEntity>,
        sessionSamples: Map<Long, List<SessionSampleEntity>> = emptyMap(),
        wholeSessionIds: Set<Long>? = null,
        sampledData: SampledData? = null,
    ): Rates {
        data class Observation(val on: Double, val off: Double, val mah: Double, val weight: Double, val durationMs: Long)
        val observations = sessions.mapNotNull { s ->
            val mah = s.mahDelta?.toDouble() ?: return@mapNotNull null
            if ((wholeSessionIds != null && s.id !in wholeSessionIds) || s.type != SessionEntity.TYPE_DISCHARGE || s.endTs == null ||
                s.interrupted || s.crossesProfileBoundary || s.maxGapSec > 1800 || mah <= 0 || s.activeMs <= 0 ||
                s.screenOnMs !in 0..s.activeMs || abs(s.deltaSoc ?: 0) < 5) return@mapNotNull null
            val on = s.screenOnMs / 3_600_000.0
            val off = (s.activeMs - s.screenOnMs) / 3_600_000.0
            val temperature = s.avgTempDeciC
            val factor = when {
                temperature == null -> 1.0
                temperature < 100 || temperature > 450 -> 0.7
                temperature < 150 || temperature > 400 -> 0.85
                else -> 1.0
            }
            Observation(on, off, mah, abs(s.deltaSoc!!).toDouble() * factor, s.activeMs)
        }
        var aa = 0.0; var bb = 0.0; var ab = 0.0; var ay = 0.0; var by = 0.0
        for (o in observations) {
            aa += o.weight * o.on * o.on; bb += o.weight * o.off * o.off
            ab += o.weight * o.on * o.off
            ay += o.weight * o.on * o.mah; by += o.weight * o.off * o.mah
        }
        val onHours = observations.sumOf { it.on }
        val offHours = observations.sumOf { it.off }
        val determinant = aa * bb - ab * ab
        var on: Float? = null
        var off: Float? = null
        var sampledDurationMs = 0L
        var sampledSessionCount = 0
        var sampledFallback = false
        if (observations.size >= 2 && onHours >= MIN_STATE_HOURS && offHours >= MIN_STATE_HOURS &&
            aa * bb > 0 && determinant / (aa * bb) > 1e-4) {
            on = ((bb * ay - ab * by) / determinant).toFloat().takeIf { it.isFinite() && it in 50f..5000f }
            off = ((aa * by - ab * ay) / determinant).toFloat().takeIf { it.isFinite() && it in 1f..2000f }
            // An impossible solution is evidence of a bad fit, not a zero standby rate.
            if (on == null || off == null) { on = null; off = null }
        }
        fun directRate(screenOn: Boolean): Float? {
            val pure = observations.filter { o ->
                if (screenOn) o.off <= (o.on + o.off) * 0.02 else o.on <= (o.on + o.off) * 0.02
            }
            if (pure.sumOf { if (screenOn) it.on else it.off } < MIN_STATE_HOURS) return null
            val hours = pure.sumOf { it.weight * (if (screenOn) it.on else it.off) }
            if (hours <= 0) return null
            return (pure.sumOf { it.weight * it.mah } / hours).toFloat()
                .takeIf { it.isFinite() && it in (if (screenOn) 50f else 1f)..(if (screenOn) 5000f else 2000f) }
        }
        if (on == null) on = directRate(true)
        if (off == null) off = directRate(false)
        // Different foreground workloads can make the two-state session fit
        // impossible. Same-state counter slopes remain observable without
        // assuming all sessions used the screen at the same drain rate.
        if ((on == null || off == null) && (sessionSamples.isNotEmpty() || sampledData != null)) {
            val sampled = sampledData ?: sampledRates(sessions, sessionSamples)
            if (on == null && sampled.on != null) { on = sampled.on; sampledFallback = true }
            if (off == null && sampled.off != null) { off = sampled.off; sampledFallback = true }
            sampledDurationMs = sampled.durationMs
            sampledSessionCount = sampled.sessionCount
        }
        val ratio = if (onHours + offHours > 0) (onHours / (onHours + offHours)).toFloat() else null
        val fullDurationMs = observations.sumOf { it.durationMs }
        return Rates(on, off, ratio, maxOf(observations.size, sampledSessionCount),
            if (sampledFallback) sampledDurationMs else if (on != null || off != null) fullDurationMs else 0L, sampledFallback)
    }

    data class SampledData(val on: Float?, val off: Float?, val durationMs: Long, val sessionCount: Int)
    private fun sampledRates(
        sessions: List<SessionEntity>,
        samplesBySession: Map<Long, List<SessionSampleEntity>>,
    ): SampledData {
        val accumulator = SampleAccumulator()
        for (session in sessions) {
            accumulator.begin(session)
            samplesBySession[session.id].orEmpty().sortedWith(compareBy<SessionSampleEntity> { it.ts }.thenBy { it.id })
                .forEach(accumulator::accept)
            accumulator.end()
        }
        return accumulator.result()
    }

    /** Retains only the current continuous window endpoints; page boundaries are not data gaps. */
    class SampleAccumulator {
        private val hours = DoubleArray(2)
        private val mah = DoubleArray(2)
        private val validSessionIds = mutableSetOf<Long>()
        private var session: SessionEntity? = null
        private var first: SessionSampleEntity? = null
        private var previous: SessionSampleEntity? = null

        fun begin(header: SessionEntity) {
            end()
            session = header.takeIf { it.endTs != null && it.type == SessionEntity.TYPE_DISCHARGE &&
                !it.interrupted && !it.crossesProfileBoundary && it.maxGapSec <= 1800 &&
                abs(it.deltaSoc ?: 0) >= 5 && (it.mahDelta ?: 0) > 0 && it.activeMs > 0 &&
                it.screenOnMs in 0..it.activeMs }
        }

        fun accept(sample: SessionSampleEntity) {
            val header = session ?: return
            if (sample.sessionId != header.id || sample.ts !in header.startTs..header.endTs!!) return
            val counter = sample.chargeCounterUah
            if (counter == null || counter !in 0..30_000_000L) {
                finishWindow()
                first = null; previous = null
                return
            }
            val last = previous
            if (last != null) {
                val gap = sample.ts - last.ts
                val drop = last.chargeCounterUah!! - counter
                val maxGap = if (sample.screenOn) MAX_ON_GAP_MS else MAX_OFF_GAP_MS
                if (sample.screenOn != last.screenOn || gap !in 1..maxGap ||
                    drop < 0 || drop > MAX_COUNTER_RATE_UAH_PER_HOUR * gap / 3_600_000) {
                    finishWindow()
                    first = null
                }
            }
            if (first == null) first = sample
            previous = sample
        }

        fun end() {
            finishWindow()
            first = null; previous = null; session = null
        }

        fun result(): SampledData {
            end()
            fun rate(state: Int, min: Float, max: Float): Float? {
                if (hours[state] < MIN_STATE_HOURS) return null
                return (mah[state] / hours[state]).toFloat().takeIf { it.isFinite() && it in min..max }
            }
            return SampledData(rate(1, 50f, 5000f), rate(0, 1f, 2000f),
                ((hours[0] + hours[1]) * 3_600_000).toLong(), validSessionIds.size)
        }

        private fun finishWindow() {
            val header = session ?: return
            val start = first ?: return
            val end = previous ?: return
            val duration = end.ts - start.ts
            if (duration < MIN_WINDOW_MS) return
            val usedMah = (start.chargeCounterUah!! - end.chargeCounterUah!!) / 1000.0
            val elapsedHours = duration / 3_600_000.0
            val rate = usedMah / elapsedHours
            val maxRate = if (start.screenOn) 5000.0 else 2000.0
            if (!rate.isFinite() || rate !in 0.0..maxRate) return
            val state = if (start.screenOn) 1 else 0
            hours[state] += elapsedHours
            mah[state] += usedMah
            validSessionIds += header.id
        }
    }

    fun hours(capacityMah: Int?, rate: Float?, soc: Int = 100): Float? {
        if (capacityMah == null || capacityMah <= 0 || rate == null || !rate.isFinite() || rate <= 0 || soc !in 0..100) return null
        return capacityMah / rate * (soc / 100f)
    }
}
