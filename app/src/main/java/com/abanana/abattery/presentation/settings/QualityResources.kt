package com.abanana.abattery.presentation.settings

import com.abanana.abattery.R
import com.abanana.abattery.data.health.QualitySummary
import com.abanana.abattery.data.health.EstimateChangeReason
import com.abanana.abattery.data.health.SessionQualityReason

fun qualitySummaryRes(summary: QualitySummary) = when (summary) {
    QualitySummary.ACCUMULATING -> R.string.quality_accumulating
    QualitySummary.FEW_SAMPLES -> R.string.quality_few
    QualitySummary.ANOMALOUS_SAMPLES -> R.string.quality_anomalous
    QualitySummary.VARIABLE -> R.string.quality_variable
    QualitySummary.STABLE -> R.string.quality_stable
}

fun changeReasonRes(reason: EstimateChangeReason) = when (reason) {
    EstimateChangeReason.NEW_VALID_MEASUREMENT -> R.string.change_new_valid
    EstimateChangeReason.OLDER_MEASUREMENT_LEFT_WINDOW -> R.string.change_window_left
    EstimateChangeReason.ANOMALOUS_MEASUREMENT_EXCLUDED -> R.string.change_anomaly
    EstimateChangeReason.DESIGN_CAPACITY_CHANGED -> R.string.change_capacity
    EstimateChangeReason.PROFILE_CHANGED -> R.string.change_profile
    EstimateChangeReason.RETENTION_CHANGED_AVAILABLE_DATA -> R.string.change_retention
    EstimateChangeReason.CENTERED_WINDOW_UPDATED -> R.string.change_centered
}

fun qualityReasonRes(reason: SessionQualityReason) = when (reason) {
    SessionQualityReason.NOT_CHARGE -> R.string.quality_reason_not_charge
    SessionQualityReason.UNFINISHED -> R.string.quality_reason_unfinished
    SessionQualityReason.INTERRUPTED -> R.string.quality_reason_interrupted
    SessionQualityReason.PROFILE_BOUNDARY -> R.string.quality_reason_profile_boundary
    SessionQualityReason.DETAILS_UNAVAILABLE -> R.string.quality_reason_details_unavailable
    SessionQualityReason.SOC_MISSING -> R.string.quality_reason_soc_missing
    SessionQualityReason.SOC_INVALID -> R.string.quality_reason_soc_invalid
    SessionQualityReason.SOC_REVERSED -> R.string.quality_reason_soc_reversed
    SessionQualityReason.SOC_JUMP -> R.string.quality_reason_soc_jump
    SessionQualityReason.SOC_SPAN_SMALL -> R.string.quality_reason_soc_span_small
    SessionQualityReason.CAPACITY_MISSING -> R.string.quality_reason_capacity_missing
    SessionQualityReason.CAPACITY_IMPLAUSIBLE -> R.string.quality_reason_capacity_implausible
    SessionQualityReason.COUNTER_MISSING -> R.string.quality_reason_counter_missing
    SessionQualityReason.COUNTER_INVALID -> R.string.quality_reason_counter_invalid
    SessionQualityReason.COUNTER_REVERSED -> R.string.quality_reason_counter_reversed
    SessionQualityReason.COUNTER_JUMP -> R.string.quality_reason_counter_jump
    SessionQualityReason.SAMPLE_GAP -> R.string.quality_reason_sample_gap
    SessionQualityReason.TIME_ORDER -> R.string.quality_reason_time_order
    SessionQualityReason.NET_DISCHARGE -> R.string.quality_reason_net_discharge
}
