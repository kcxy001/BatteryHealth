package com.abanana.abattery.presentation.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abanana.abattery.R
import com.abanana.abattery.data.health.ForecastEvidence
import com.abanana.abattery.data.health.CapacityComparison
import com.abanana.abattery.data.health.CapacityDirection
import com.abanana.abattery.data.health.ComparisonStatus
import com.abanana.abattery.presentation.battery.BatteryViewModel
import com.abanana.abattery.presentation.battery.BatteryLifecycleEffect
import com.abanana.abattery.presentation.battery.formatLifeSpan
import com.abanana.abattery.presentation.components.*
import com.abanana.abattery.ui.theme.*

@Composable
fun EstimateExplanationScreen(onBack: () -> Unit, viewModel: BatteryViewModel = hiltViewModel(LocalContext.current as ComponentActivity)) {
    BatteryLifecycleEffect(viewModel)
    val health by viewModel.healthState.collectAsStateWithLifecycle()
    val pointColor by viewModel.measurementColor.collectAsStateWithLifecycle()
    val fitColor by viewModel.fitColor.collectAsStateWithLifecycle()
    val smoothing by viewModel.smoothingDays.collectAsStateWithLifecycle()
    val c = AppTheme.colors
    val e = health.explanation
    val na = stringResource(R.string.value_na)
    Column(Modifier.fillMaxSize().background(c.background)) {
        FeatureTopBar(stringResource(R.string.estimate_explanation), onBack, adaptive = true, contentColumns = 1)
        AdaptivePage(Modifier.weight(1f), maxColumns = 1) {
            item("summary") { SectionCard {
                SectionLabel(stringResource(qualitySummaryRes(health.qualitySummary)))
                Text(stringResource(R.string.estimate_count_scope), color = c.onSurfaceVar, style = AppTextStyles.body)
                FeatureInfoRow(stringResource(R.string.estimate_completed_count), stringResource(R.string.estimate_count_value, e.completedSampleCount))
                FeatureInfoRow(stringResource(R.string.estimate_eligible_count), stringResource(R.string.estimate_count_value, e.eligibleSampleCount))
                FeatureInfoRow(stringResource(R.string.estimate_excluded_count), stringResource(R.string.estimate_count_value, e.excludedSampleCount))
                if (e.pendingSampleCount > 0) FeatureInfoRow(stringResource(R.string.estimate_pending_count), stringResource(R.string.estimate_count_value, e.pendingSampleCount))
                FeatureInfoRow(stringResource(R.string.estimate_used_count), stringResource(
                    if (e.usedSampleCount > 0) R.string.estimate_recent_count_value else R.string.estimate_count_value, e.usedSampleCount))
                FeatureInfoRow(stringResource(R.string.profile_capacity), e.designCapacityMah?.let { "$it mAh" } ?: na)
                FeatureInfoRow(stringResource(R.string.profile_capacity_source), capacitySource(e.capacitySource))
            }
            }
            if (e.comparison.previous.count > 0) item("capacity-comparison") { CapacityComparisonCard(e.comparison) }
            if (e.changeReasons.isNotEmpty()) item("changes") { SectionCard {
                SectionLabel(stringResource(R.string.estimate_changes))
                e.changeReasons.forEach { Text(stringResource(changeReasonRes(it)), color = c.onSurface, style = AppTextStyles.body) }
            }
            }
            item("measurement-evidence") { SectionCard { ExpandableSection(stringResource(R.string.estimate_measurement_basis)) {
                FeatureInfoRow(stringResource(R.string.estimate_source), stringResource(R.string.estimate_source_counter))
                FeatureInfoRow(stringResource(R.string.estimate_span), if (e.minSocSpan != null && e.maxSocSpan != null) "${e.minSocSpan}–${e.maxSocSpan}%" else na)
                FeatureInfoRow(stringResource(R.string.estimate_duration), formatLifeSpan(e.effectiveDurationMs / 3_600_000f))
                FeatureInfoRow(stringResource(R.string.estimate_coverage), "%.1f%%".format(e.coverageRatio * 100))
                FeatureInfoRow(stringResource(R.string.estimate_dispersion), e.dispersionRatio?.let { "%.1f%%".format(it * 100) } ?: na)
                Text(stringResource(R.string.estimate_window), color = c.onSurfaceVar, style = AppTextStyles.body)
                Text(e.windowFromMs?.let(::formatTimestamp) ?: na, color = c.onSurface, style = AppTextStyles.body)
                Text(e.windowToMs?.let { "→ ${formatTimestamp(it)}" } ?: na, color = c.onSurface, style = AppTextStyles.body)
                Text(stringResource(R.string.estimate_updated), color = c.onSurfaceVar, style = AppTextStyles.body)
                Text(e.lastMeasurementAtMs?.let(::formatTimestamp) ?: na, color = c.onSurface, style = AppTextStyles.body)
                Text(stringResource(R.string.estimate_measurement_method), color = c.onSurfaceVar, style = AppTextStyles.body)
                Text(stringResource(R.string.estimate_aggregation_method), color = c.onSurfaceVar, style = AppTextStyles.body)
                Text(stringResource(R.string.health_weight_hint), color = c.onSurfaceVar, style = AppTextStyles.body)
                if (smoothing > 0) Text(stringResource(R.string.health_smoothing_hint, "%.1f".format(smoothing / 2.0)),
                    color = c.onSurfaceVar, style = AppTextStyles.body)
                else FeatureInfoRow(stringResource(R.string.health_smoothing), stringResource(R.string.health_smoothing_off))
                Text(stringResource(R.string.estimate_historical_notice), color = c.onSurfaceVar, style = AppTextStyles.body)
            } }
            }
            item("chart-colors") { SettingsSection(stringResource(R.string.chart_colors)) {
                ChartColorSetting(stringResource(R.string.chart_color_measurement), pointColor, c.healthMeasurement, viewModel::setMeasurementColor)
                ChartColorSetting(stringResource(R.string.chart_color_fit), fitColor, c.healthFit, viewModel::setFitColor)
            } }
        }
    }
}

@Composable
fun ForecastEvidenceDetails(title: String, evidence: ForecastEvidence, showInsufficient: Boolean = true) {
    val c = AppTheme.colors
    if (showInsufficient) evidence.insufficientReasons.map { reason -> when (reason) {
        "capacity_accumulating" -> R.string.forecast_need_capacity
        "screen_on_data_insufficient" -> R.string.forecast_need_screen_on
        "standby_data_insufficient" -> R.string.forecast_need_standby
        "charge_tail_insufficient" -> R.string.forecast_need_charge
        else -> R.string.forecast_insufficient
    } }.distinct().forEach { Text(stringResource(it), color = c.onSurfaceVar, style = AppTextStyles.body) }
    ExpandableSection(title) {
        FeatureInfoRow(stringResource(R.string.estimate_source), stringResource(when (evidence.source) {
            "foreground_apps", "app_usage", "foreground_device_drain" -> R.string.forecast_source_apps
            "measured_discharge", "discharge_sessions", "two_state_discharge_fit" -> R.string.forecast_source_history
            "live_charge", "recent_charge_rate", "charge_sessions", "recent_charge_counter_tail" -> R.string.forecast_source_rate
            "same_state_counter_windows" -> R.string.forecast_source_windows
            "accumulating" -> R.string.quality_accumulating
            else -> R.string.forecast_source_fallback
        }))
        FeatureInfoRow(stringResource(R.string.forecast_session_count), stringResource(R.string.estimate_count_value, evidence.validSessionCount))
        FeatureInfoRow(stringResource(R.string.estimate_duration), formatLifeSpan(evidence.validDurationMs / 3_600_000f))
        FeatureInfoRow(stringResource(R.string.estimate_coverage), "%.1f%%".format(evidence.coverageRatio * 100))
        evidence.latestMeasurementAtMs?.let { FeatureInfoRow(stringResource(R.string.estimate_updated), formatTimestamp(it)) }
    }
}

@Composable
private fun CapacityComparisonCard(comparison: CapacityComparison) {
    val c = AppTheme.colors
    SectionCard {
        SectionLabel(stringResource(R.string.capacity_comparison_title))
        listOf(R.string.capacity_comparison_recent to comparison.recent, R.string.capacity_comparison_previous to comparison.previous).forEach { (title, group) ->
            FeatureInfoRow(stringResource(title), group.capacityMah?.let {
                stringResource(R.string.capacity_comparison_group_value, it, group.count)
            } ?: stringResource(R.string.value_na))
        }
        comparison.deltaMah?.let { FeatureInfoRow(stringResource(R.string.capacity_comparison_delta), "%+d mAh".format(it)) }
        Text(stringResource(when (comparison.status) {
            ComparisonStatus.ACCUMULATING -> R.string.capacity_comparison_accumulating
            ComparisonStatus.BASELINE_CHANGED -> R.string.capacity_comparison_baseline
            ComparisonStatus.METHOD_CHANGED -> R.string.capacity_comparison_method
            ComparisonStatus.COMPARABLE -> R.string.capacity_comparison_notice
        }), style = AppTextStyles.body, color = c.onSurfaceVar)
        when (comparison.direction) {
            CapacityDirection.UP -> Text(stringResource(R.string.capacity_comparison_up), style = AppTextStyles.body, color = c.onSurface)
            CapacityDirection.DOWN -> Text(stringResource(R.string.capacity_comparison_down), style = AppTextStyles.body, color = c.onSurface)
            CapacityDirection.NONE -> Unit
        }
        ExpandableSection(stringResource(R.string.capacity_comparison_basis)) {
            listOf(R.string.capacity_comparison_recent to comparison.recent, R.string.capacity_comparison_previous to comparison.previous).forEach { (title, group) ->
                SectionLabel(stringResource(title))
                if (group.fromMs != null && group.toMs != null) Text("${formatTimestamp(group.fromMs)} → ${formatTimestamp(group.toMs)}",
                    style = AppTextStyles.body, color = c.onSurfaceVar)
            }
            Text(stringResource(R.string.capacity_comparison_rule), style = AppTextStyles.body, color = c.onSurfaceVar)
        }
    }
}
