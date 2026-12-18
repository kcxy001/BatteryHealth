// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.battery

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.abanana.abattery.R
import com.abanana.abattery.presentation.components.*
import com.abanana.abattery.presentation.locale.labelRes
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.UiSpacing
import com.abanana.abattery.ui.theme.UiSize
import com.abanana.abattery.ui.theme.ThemeMode
import com.abanana.abattery.util.formatBatteryCycleCount
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow

@Composable
fun BatteryScreen(
    viewModel: BatteryViewModel = hiltViewModel(LocalContext.current as ComponentActivity),
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenBatteryLife: () -> Unit = {},
    onOpenSession: (Long) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenProfiles: () -> Unit = {},
    onOpenExplanation: () -> Unit = {},
) {
    BatteryLifecycleEffect(viewModel)
    val c = AppTheme.colors
    val scrollState = rememberScrollState()
    Column(Modifier.fillMaxSize().background(c.background)) {
        ACheckTopBar(themeMode, onThemeModeChange)
        AdaptivePage(Modifier.weight(1f).align(Alignment.CenterHorizontally), scrollState) {
            item("status") { StatusCard(viewModel, onOpenBatteryLife) }
            item("health") { HealthCard(viewModel, onOpenSession, onOpenExplanation) }
            item("monitoring") { MonitoringCard(viewModel, onOpenSettings) }
            item("metrics") { BatteryMetricsCard(viewModel, scrollState, onOpenProfiles) }
            item("current") { CurrentChartCard(viewModel, scrollState) }
            item("history") { HistoryOverviewCard(viewModel, scrollState, onOpenHistory) }
        }
    }
}

// Six fixed cards are kept composed to avoid rebuilding chart controls during
// fast scrolling. Frequent readings invalidate only the card displaying them.
@Composable
private fun StatusCard(viewModel: BatteryViewModel, onOpenBatteryLife: () -> Unit) {
    val info by viewModel.batteryStatus.collectAsStateWithLifecycle()
    val forecast by viewModel.forecast.collectAsStateWithLifecycle()
    val c = AppTheme.colors
    val na = stringResource(R.string.em_dash)
    val progress = animateFloatAsState((info?.percent ?: 0) / 100f,
        animationSpec = tween(280), label = "battery_level")
    SectionCard {
        SectionLabel(stringResource(R.string.section_status))
        Spacer(Modifier.height(UiSpacing.item))
        ValueRow(info?.let { stringResource(it.chargeStatus.labelRes()) } ?: na,
            info?.let { "${it.percent}%" } ?: na, labelStyle = AppTextStyles.hero,
            valueStyle = AppTextStyles.hero, labelColor = c.onSurface, valueColor = c.primaryGreen)
        LinearProgressIndicator(progress = { progress.value }, modifier = Modifier.fillMaxWidth().height(UiSize.heroProgress),
            color = c.primaryGreen, trackColor = c.surfaceHighest)
        Spacer(Modifier.height(UiSpacing.card))
        SectionHeader(label = {
            Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
                Text(stringResource(R.string.life_remaining_headline), style = AppTextStyles.body, color = c.onSurfaceVar)
                Text(forecast.remainingScreenOnHours?.let { formatLifeHours(it) }
                    ?: stringResource(R.string.life_learning), style = AppTextStyles.hero, color = c.onSurface)
            }
        }, action = { FineAction(stringResource(R.string.battery_life_detail_title) + " ›", onOpenBatteryLife) })
    }
}

@Composable
private fun HealthCard(viewModel: BatteryViewModel, onOpenSession: (Long) -> Unit, onOpenExplanation: () -> Unit) {
    val health by viewModel.healthState.collectAsStateWithLifecycle()
    val healthPoints by viewModel.healthHistory.collectAsStateWithLifecycle()
    val smoothing by viewModel.smoothingDays.collectAsStateWithLifecycle()
    val displayDays by viewModel.healthDisplayDays.collectAsStateWithLifecycle()
    val pointColor by viewModel.measurementColor.collectAsStateWithLifecycle()
    val fitColor by viewModel.fitColor.collectAsStateWithLifecycle()
    val c = AppTheme.colors
    val na = stringResource(R.string.em_dash)
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
            Icon(Icons.Filled.Favorite, contentDescription = null, tint = c.primaryGreen, modifier = Modifier.size(UiSize.sectionIcon))
            SectionLabel(stringResource(R.string.section_health))
        }
        Spacer(Modifier.height(UiSpacing.item))
        Text(health.healthPercent?.let { stringResource(R.string.health_percent_value, it) } ?: na,
            style = AppTextStyles.hero, color = c.onSurface)
        health.actualCapacityMah?.let { InfoRow(stringResource(R.string.health_estimated_capacity), "$it mAh") }
        SectionHeader(label = {
            Text(stringResource(com.abanana.abattery.presentation.settings.qualitySummaryRes(health.qualitySummary)),
                style = AppTextStyles.supporting, color = c.onSurfaceVar)
        }, action = { FineAction(stringResource(R.string.estimate_explanation), onOpenExplanation) })
        HealthHistoryChart(healthPoints, smoothing, viewModel::setSmoothingDays, System.currentTimeMillis(), onOpenSession,
            displayDays, viewModel::setHealthDisplayDays,
            com.abanana.abattery.data.health.HealthChartColors.argb(pointColor)?.let { androidx.compose.ui.graphics.Color(it) } ?: c.healthMeasurement,
            com.abanana.abattery.data.health.HealthChartColors.argb(fitColor)?.let { androidx.compose.ui.graphics.Color(it) } ?: c.healthFit)
    }
}

@Composable
private fun BatteryMetricsCard(viewModel: BatteryViewModel, scrollState: ScrollState, onOpenProfiles: () -> Unit) {
    val visibility = remember { CardVisibility() }
    val info by viewModel.batteryInfo.collectWhileVisible(visibility.visible && !scrollState.isScrollInProgress)
    val na = stringResource(R.string.em_dash)
    SectionCard(modifier = visibility.modifier) {
        SectionHeader(label = { SectionLabel(stringResource(R.string.battery_profiles)) },
            action = { FineAction(stringResource(R.string.view_all), onOpenProfiles) })
        InfoRow(stringResource(R.string.section_voltage), info?.voltageV?.takeIf { it > 0 }?.let { "%.3f V".format(it) } ?: na)
        InfoRow(stringResource(R.string.section_power), info?.chargePowerW?.let { "%.2f W".format(it) } ?: na)
        InfoRow(stringResource(R.string.label_cycle_count), formatBatteryCycleCount(info?.cycleCount,
            info?.cycleCountEstimated == true, na, stringResource(R.string.cycle_estimated)))
    }
}

@Composable
private fun CurrentChartCard(viewModel: BatteryViewModel, scrollState: ScrollState) {
    val visibility = remember { CardVisibility() }
    // Retain the last plot during drags/flings; StateFlow delivers the latest
    // reading immediately when scrolling settles. Sampling keeps running.
    val updates = visibility.visible && !scrollState.isScrollInProgress
    val info by viewModel.batteryInfo.collectWhileVisible(updates)
    val current by viewModel.currentSeries.collectWhileVisible(updates)
    val currentRange by viewModel.currentRange.collectAsStateWithLifecycle()
    val now by viewModel.chartNow.collectWhileVisible(updates)
    val na = stringResource(R.string.em_dash)
    SectionCard(modifier = visibility.modifier) {
        ChartHeader(stringResource(R.string.current_flow_title), info?.currentMicroA?.let { "%+.0f mA".format(it / 1000f) } ?: na)
        TimeRangeChart(current, currentRange, viewModel::setCurrentRange, now, "mA", includeZero = true)
    }
}

@Composable
private fun HistoryOverviewCard(viewModel: BatteryViewModel, scrollState: ScrollState, onOpenHistory: () -> Unit) {
    val visibility = remember { CardVisibility() }
    val updates = visibility.visible && !scrollState.isScrollInProgress
    val history by viewModel.history.collectAsStateWithLifecycle()
    val temperature by viewModel.temperatureSeries.collectWhileVisible(updates)
    val temperatureRange by viewModel.temperatureRange.collectAsStateWithLifecycle()
    val now by viewModel.chartNow.collectWhileVisible(updates)
    val c = AppTheme.colors
    val na = stringResource(R.string.em_dash)
    SectionCard(modifier = visibility.modifier) {
        SectionHeader(label = { SectionLabel(stringResource(R.string.section_history_overview)) },
            action = { FineAction(stringResource(R.string.view_all), onOpenHistory) })
        InfoRow(stringResource(R.string.overview_charge_count), stringResource(R.string.overview_count_value, history.chargeTotal))
        InfoRow(stringResource(R.string.overview_discharge_count), stringResource(R.string.overview_count_value, history.dischargeTotal))
        val lastCharge = history.chargeSessions.firstOrNull()
        InfoRow(stringResource(R.string.overview_last_charge), lastCharge?.let {
            (it.mahDelta?.let { d -> "+$d mAh" } ?: na) + " · " +
                SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(it.startTs))
        } ?: na)
        SectionDivider()
        ChartHeader(stringResource(R.string.section_temperature), temperature.lastOrNull { it.value != null }?.value?.let { "%.1f °C".format(it) } ?: na)
        TimeRangeChart(temperature, temperatureRange, viewModel::setTemperatureRange, now, "°C", color = c.secondary)
    }
}

/** Retain card composition while stopping frequent updates outside the viewport. */
private class CardVisibility {
    var visible by mutableStateOf(false)
    val modifier = Modifier.onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        visible = bounds.height > 0f && bounds.width > 0f
    }
}

@Composable
private fun <T> StateFlow<T>.collectWhileVisible(visible: Boolean): State<T> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember(this) { mutableStateOf(value) }
    LaunchedEffect(this, visible, lifecycle) {
        if (visible) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            this@collectWhileVisible.collect { state.value = it }
        }
    }
    return state
}

@Composable
private fun ChartHeader(title: String, value: String) {
    ValueRow(title, value, labelStyle = AppTextStyles.cardTitle, valueStyle = AppTextStyles.metric,
        labelColor = AppTheme.colors.onSurface)
}

@Composable
private fun MonitoringCard(viewModel: BatteryViewModel, onOpenSettings: () -> Unit) {
    val monitor by viewModel.monitorState.collectAsStateWithLifecycle()
    val nowMs by viewModel.monitorNow.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val hideNotification by viewModel.hideNotification.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val batteryStatus by viewModel.batteryStatus.collectAsStateWithLifecycle()
    val c = AppTheme.colors
    val context = LocalContext.current
    val interactive = (context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
    val stale = monitor.running && monitor.lastSampleTs?.let { nowMs - it > settings.staleAfterMs(batteryStatus?.isCharging == true, interactive) } == true
    SectionCard {
        SectionHeader(label = { SectionLabel(stringResource(R.string.section_monitor)) },
            action = { FineAction(stringResource(R.string.monitor_settings), onOpenSettings) })
        Spacer(Modifier.height(UiSpacing.item))
        ResponsivePair(first = { modifier ->
            SwitchRow(stringResource(R.string.monitor_sampling), monitor.running,
                { if (it) viewModel.startMonitor() else viewModel.stopMonitor() }, modifier)
        }, second = { modifier ->
            SwitchRow(stringResource(R.string.monitor_hide_notification), hideNotification, viewModel::setHideNotification, modifier)
        })
        Spacer(Modifier.height(UiSpacing.section))
        ResponsivePair(first = { modifier ->
            MonitorMetric(stringResource(R.string.monitor_today_samples), monitor.todaySamples.toString(), modifier)
        }, second = { modifier ->
            MonitorMetric(stringResource(R.string.monitor_session_charged),
                monitor.openSessionMahIn?.let { "+$it mAh" } ?: stringResource(R.string.em_dash), modifier)
        })
        FineAction(stringResource(R.string.notif_channel_settings),
            { context.startActivity(viewModel.notificationChannelSettingsIntent()) }, Modifier.align(Alignment.End))
        if (!monitor.running || stale) {
            Text(stringResource(if (stale) R.string.monitor_sampling_stale else R.string.monitor_status_stopped),
                color = c.secondary, style = AppTextStyles.body)
        }
        if (!permissions.keepAlive) {
            OutlinedButton(onClick = { context.startActivity(viewModel.ignoreBatteryOptimizationsIntent()) },
                modifier = Modifier.heightIn(min = UiSize.touchTarget),
                contentPadding = PaddingValues(horizontal = UiSpacing.page, vertical = UiSpacing.row)) {
                Text(stringResource(R.string.monitor_keepalive), style = AppTextStyles.action)
            }
            Text(stringResource(keepAliveHintRes()), color = c.onSurfaceVar, style = AppTextStyles.supporting)
        }
        if (!permissions.usage) {
            OutlinedButton(onClick = { context.startActivity(viewModel.usageAccessIntent()) },
                modifier = Modifier.heightIn(min = UiSize.touchTarget),
                contentPadding = PaddingValues(horizontal = UiSpacing.page, vertical = UiSpacing.row)) {
                Text(stringResource(R.string.usage_access), style = AppTextStyles.action)
            }
        }
    }
}

@Composable
private fun MonitorMetric(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
        Text(label, color = AppTheme.colors.onSurfaceVar, style = AppTextStyles.body)
        Text(value, color = AppTheme.colors.onSurface, style = AppTextStyles.metric)
    }
}

private fun keepAliveHintRes(): Int = when {
    Build.MANUFACTURER.contains("xiaomi", true) -> R.string.monitor_hint_hyperos
    Build.MANUFACTURER.contains("nubia", true) || Build.BRAND.contains("redmagic", true) -> R.string.monitor_hint_redmagic
    else -> R.string.monitor_hint_generic
}

@Composable
internal fun formatLifeHours(hours: Float): String {
    var h = hours.toInt()
    var m = ((hours - h) * 60f).roundToInt()
    if (m == 60) { h += 1; m = 0 }
    return stringResource(R.string.life_hours_value, h, m)
}
