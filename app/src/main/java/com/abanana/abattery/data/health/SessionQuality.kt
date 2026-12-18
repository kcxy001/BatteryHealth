package com.abanana.abattery.data.health

import com.abanana.abattery.domain.model.BatteryCapacityRules

import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import kotlin.math.abs

/** Stable, persisted codes. Eligibility is distinct from the existing five SOC contribution weights. */
enum class SessionQualityReason(val code: String) {
    NOT_CHARGE("not_charge"), UNFINISHED("unfinished"), INTERRUPTED("interrupted"),
    PROFILE_BOUNDARY("profile_boundary"), DETAILS_UNAVAILABLE("details_unavailable"),
    SOC_MISSING("soc_missing"), SOC_INVALID("soc_invalid"), SOC_REVERSED("soc_reversed"),
    SOC_JUMP("soc_jump"), SOC_SPAN_SMALL("soc_span_small"), CAPACITY_MISSING("capacity_missing"),
    CAPACITY_IMPLAUSIBLE("capacity_implausible"), COUNTER_MISSING("counter_missing"),
    COUNTER_INVALID("counter_invalid"), COUNTER_REVERSED("counter_reversed"),
    COUNTER_JUMP("counter_jump"), SAMPLE_GAP("sample_gap"), TIME_ORDER("time_order"), NET_DISCHARGE("net_discharge");

    companion object {
        fun fromCode(code: String): SessionQualityReason? = entries.firstOrNull { it.code == code }
        fun decode(codes: String): List<SessionQualityReason> = codes.split(',').mapNotNull(::fromCode)
    }
}

/** Pure full-series evaluator; the accumulator lets Room feed bounded pages without retaining readings. */
object SessionQuality {
    const val VERSION = 2
    const val MAX_HEALTH_GAP_MS = 30 * 60_000L
    const val MAX_COUNTER_UAH = BatteryCapacityRules.MAX_MAH * BatteryCapacityRules.UAH_PER_MAH
    const val MAX_COUNTER_RATE_UAH_PER_HOUR = 30_000_000L
    const val REVERSE_TOLERANCE_UAH = 5_000L
    private const val MAX_EVIDENCE_EVENTS = 16

    data class Result(
        val eligible: Boolean,
        val reasons: List<SessionQualityReason>,
        val evidence: String,
        val sampleCount: Int,
        val coverageRatio: Float,
        val effectiveDurationMs: Long,
        val maxGapMs: Long,
        val version: Int = VERSION,
        val measurement: ChargeMeasurement? = null,
    ) {
        val reasonCodes: String get() = reasons.joinToString(",") { it.code }
    }

    fun evaluate(session: SessionEntity, samples: List<SessionSampleEntity>): Result =
        Accumulator(session).also { accumulator ->
            samples.sortedWith(compareBy<SessionSampleEntity> { it.ts }.thenBy { it.id }).forEach(accumulator::accept)
        }.finish()

    class Accumulator(private val session: SessionEntity) {
        private val reasons = linkedSetOf<SessionQualityReason>()
        private val events = mutableListOf<String>()
        private var previous: SessionSampleEntity? = null
        private var count = 0
        private var coveredMs = 0L
        private var maxGap = 0L
        private var finished: Result? = null
        private val chargeSegments = if (session.type == SessionEntity.TYPE_CHARGE) ChargeSegmentAnalysis.Accumulator() else null

        init {
            if (session.type != SessionEntity.TYPE_CHARGE) reasons += SessionQualityReason.NOT_CHARGE
            if (session.endTs == null) reasons += SessionQualityReason.UNFINISHED
            if (session.interrupted) reasons += SessionQualityReason.INTERRUPTED
            if (session.crossesProfileBoundary) reasons += SessionQualityReason.PROFILE_BOUNDARY
            val start = session.startSoc
            val end = session.endSoc
            if (start == null || end == null || session.deltaSoc == null) reasons += SessionQualityReason.SOC_MISSING
            else if (start !in 0..100 || end !in 0..100 || end - start != session.deltaSoc ||
                (session.type == SessionEntity.TYPE_CHARGE && session.deltaSoc !in -100..100) ||
                (session.type == SessionEntity.TYPE_DISCHARGE && session.deltaSoc !in -100..0)) reasons += SessionQualityReason.SOC_INVALID
            if (session.type == SessionEntity.TYPE_CHARGE && (session.deltaSoc ?: 0) < HealthSnapshot.MIN_DELTA_SOC) {
                reasons += SessionQualityReason.SOC_SPAN_SMALL
            }
            if (session.mahDelta == null || session.mahDelta <= 0) reasons += SessionQualityReason.CAPACITY_MISSING
            else if (session.deltaSoc != null && session.deltaSoc >= HealthSnapshot.MIN_DELTA_SOC &&
                session.mahDelta * 100.0 / session.deltaSoc !in BatteryCapacityRules.MAH_RANGE_DOUBLE) reasons += SessionQualityReason.CAPACITY_IMPLAUSIBLE
            if (session.endTs != null && session.endTs <= session.startTs) reasons += SessionQualityReason.TIME_ORDER
        }

        fun accept(sample: SessionSampleEntity) {
            check(finished == null) { "Quality accumulator already finished" }
            if (sample.sessionId != session.id || sample.ts < session.startTs ||
                (session.endTs != null && sample.ts > session.endTs)) {
                reasons += SessionQualityReason.TIME_ORDER
                return
            }
            if (previous == null) {
                val boundary = boundary(session.startTs, session.startSoc, session.startCounterUah)
                chargeSegments?.accept(boundary)
                inspectReading(boundary)
                if (sample.ts > session.startTs) inspectPair(boundary, sample)
                else if (sample.chargeCounterUah != boundary.chargeCounterUah) {
                    reasons += SessionQualityReason.COUNTER_JUMP
                    event(SessionQualityReason.COUNTER_JUMP, boundary, sample)
                }
                if (sample.ts == session.startTs && sample.soc != boundary.soc) reasons += SessionQualityReason.SOC_INVALID
            }
            inspectReading(sample)
            chargeSegments?.accept(sample)
            previous?.let { inspectPair(it, sample) }
            previous = sample
            count++
        }

        fun finish(): Result {
            finished?.let { return it }
            if (count < 2) reasons += SessionQualityReason.DETAILS_UNAVAILABLE
            val last = previous
            if (last != null && session.endTs != null) {
                val endpoint = boundary(session.endTs, session.endSoc, session.endCounterUah)
                chargeSegments?.accept(endpoint)
                inspectReading(endpoint)
                if (endpoint.ts > last.ts) inspectPair(last, endpoint)
                else if (endpoint.ts == last.ts && endpoint.chargeCounterUah != last.chargeCounterUah) {
                    reasons += SessionQualityReason.COUNTER_JUMP
                    event(SessionQualityReason.COUNTER_JUMP, last, endpoint)
                }
                if (endpoint.ts == last.ts && endpoint.soc != last.soc) reasons += SessionQualityReason.SOC_INVALID
            }
            val duration = ((session.endTs ?: session.startTs) - session.startTs).coerceAtLeast(0L)
            val measurement = chargeSegments?.finish()
            val eligible = if (chargeSegments == null) false else measurement != null && count >= 2 &&
                session.endTs != null && !session.interrupted && !session.crossesProfileBoundary &&
                SessionQualityReason.SOC_INVALID !in reasons &&
                !(session.endTs <= session.startTs)
            if (measurement != null) {
                reasons.remove(SessionQualityReason.SOC_SPAN_SMALL)
                reasons.remove(SessionQualityReason.CAPACITY_MISSING)
                reasons.remove(SessionQualityReason.CAPACITY_IMPLAUSIBLE)
            } else if (chargeSegments != null && count >= 2 && reasons.isEmpty()) reasons += SessionQualityReason.SOC_SPAN_SMALL
            val effectiveMs = if (chargeSegments != null) measurement?.durationMs ?: 0L else coveredMs
            val coverage = if (duration > 0) (effectiveMs.toDouble() / duration).coerceIn(0.0, 1.0).toFloat() else 0f
            val evidence = "{\"version\":$VERSION,\"sessionId\":${session.id},\"sampleCount\":$count," +
                "\"durationMs\":$duration,\"effectiveDurationMs\":$effectiveMs,\"coverageRatio\":$coverage," +
                "\"maxGapMs\":$maxGap,\"deltaSoc\":${session.deltaSoc},\"mahDelta\":${session.mahDelta}," +
                "\"events\":[${events.joinToString(",")}],\"measurement\":${measurement?.toJson() ?: "null"}," +
                "\"partial\":${measurement?.isPartial(session) ?: false},\"validSegmentCount\":${chargeSegments?.validSegmentCount ?: 0}," +
                "\"netDischargeIntervals\":${chargeSegments?.netDischargeIntervals ?: 0}," +
                "\"segments\":[${chargeSegments?.segments?.joinToString(",") { it.toJson() }.orEmpty()}]}"
            return Result(eligible, reasons.toList(), evidence, count, coverage, effectiveMs, maxGap, measurement = measurement)
                .also { finished = it }
        }

        private fun boundary(ts: Long, soc: Int?, counter: Long?) = SessionSampleEntity(
            sessionId = session.id, ts = ts, soc = soc, chargeCounterUah = counter,
            currentUa = null, voltageMv = null, tempDeciC = null, screenOn = false,
        )

        private fun inspectReading(sample: SessionSampleEntity) {
            if (sample.soc == null) reasons += SessionQualityReason.SOC_MISSING
            else if (sample.soc !in 0..100) reasons += SessionQualityReason.SOC_INVALID
            if (sample.chargeCounterUah == null) reasons += SessionQualityReason.COUNTER_MISSING
            else if (sample.chargeCounterUah !in 0..MAX_COUNTER_UAH) reasons += SessionQualityReason.COUNTER_INVALID
        }

        private fun inspectPair(a: SessionSampleEntity, b: SessionSampleEntity) {
            val elapsed = b.ts - a.ts
            if (elapsed <= 0) {
                reasons += SessionQualityReason.TIME_ORDER
                event(SessionQualityReason.TIME_ORDER, a, b)
                return
            }
            maxGap = maxOf(maxGap, elapsed)
            if (elapsed > MAX_HEALTH_GAP_MS) {
                reasons += SessionQualityReason.SAMPLE_GAP
                event(SessionQualityReason.SAMPLE_GAP, a, b)
            }
            val first = a.chargeCounterUah
            val last = b.chargeCounterUah
            var valid = first != null && last != null && first in 0..MAX_COUNTER_UAH && last in 0..MAX_COUNTER_UAH
            if (first != null && last != null) {
                val delta = last - first
                val directionalDelta = if (session.type == SessionEntity.TYPE_DISCHARGE) -delta else delta
                val smoothDrain = session.type == SessionEntity.TYPE_CHARGE && ChargeSegmentAnalysis.smoothNetDrain(a, b)
                if (smoothDrain && directionalDelta < -REVERSE_TOLERANCE_UAH) reasons += SessionQualityReason.NET_DISCHARGE
                if (directionalDelta < -REVERSE_TOLERANCE_UAH && !smoothDrain) {
                    reasons += SessionQualityReason.COUNTER_REVERSED
                    event(SessionQualityReason.COUNTER_REVERSED, a, b)
                    valid = false
                }
                if (abs(delta.toDouble()) > maxOf(REVERSE_TOLERANCE_UAH.toDouble(),
                    MAX_COUNTER_RATE_UAH_PER_HOUR.toDouble() * elapsed / 3_600_000L)) {
                    reasons += SessionQualityReason.COUNTER_JUMP
                    event(SessionQualityReason.COUNTER_JUMP, a, b)
                    valid = false
                }
            }
            val socA = a.soc
            val socB = b.soc
            if (socA != null && socB != null) {
                if ((session.type == SessionEntity.TYPE_CHARGE && socB < socA - 1 && !ChargeSegmentAnalysis.smoothNetDrain(a, b)) ||
                    (session.type == SessionEntity.TYPE_DISCHARGE && socB > socA + 1)) {
                    reasons += SessionQualityReason.SOC_REVERSED
                    event(SessionQualityReason.SOC_REVERSED, a, b)
                    valid = false
                }
                // One gauge rounding step is allowed; faster multi-point jumps need review.
                if (abs(socB - socA) > 1 + elapsed / 10_000L) {
                    reasons += SessionQualityReason.SOC_JUMP
                    event(SessionQualityReason.SOC_JUMP, a, b)
                    valid = false
                }
            } else valid = false
            if (valid && elapsed <= MAX_HEALTH_GAP_MS) coveredMs += elapsed
        }

        private fun event(reason: SessionQualityReason, a: SessionSampleEntity, b: SessionSampleEntity) {
            if (events.size >= MAX_EVIDENCE_EVENTS) return
            events += "{\"reason\":\"${reason.code}\",\"fromTs\":${a.ts},\"toTs\":${b.ts}," +
                "\"elapsedMs\":${b.ts - a.ts},\"fromCounterUah\":${a.chargeCounterUah}," +
                "\"toCounterUah\":${b.chargeCounterUah},\"fromSoc\":${a.soc},\"toSoc\":${b.soc}}"
        }
    }
}
