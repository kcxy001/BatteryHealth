package com.abanana.abattery.presentation.history

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.abanana.abattery.R
import com.abanana.abattery.data.db.SessionAppUsageEntity
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.presentation.battery.BatteryViewModel
import com.abanana.abattery.presentation.battery.SessionDetailData
import com.abanana.abattery.presentation.components.InfoRow
import com.abanana.abattery.presentation.components.SectionCard
import com.abanana.abattery.presentation.components.SectionLabel
import com.abanana.abattery.presentation.components.FeatureInfoRow
import com.abanana.abattery.presentation.settings.profileName
import com.abanana.abattery.presentation.settings.qualityReasonRes
import com.abanana.abattery.presentation.settings.formatTimestamp
import com.abanana.abattery.data.health.SessionQualityReason
import com.abanana.abattery.ui.theme.*
import com.abanana.abattery.presentation.components.*
@Composable
fun SessionDetailScreen(sessionId: Long, onBack: () -> Unit,
    viewModel: BatteryViewModel = hiltViewModel(LocalContext.current as ComponentActivity)) {
    Column(Modifier.fillMaxSize().background(AppTheme.colors.background)) {
        FeatureTopBar(stringResource(R.string.session_detail_title), onBack, adaptive = true, contentColumns = 1)
        SessionDetailContent(sessionId, Modifier.weight(1f), viewModel = viewModel)
    }
}

/** One keyed query and renderer shared by the standalone route and history pane. */
@Composable
internal fun SessionDetailContent(sessionId: Long, modifier: Modifier = Modifier, revision: Long = 0,
    viewModel: BatteryViewModel = hiltViewModel(LocalContext.current as ComponentActivity)) {
    val c = AppTheme.colors
    var data by remember(sessionId) { mutableStateOf<SessionDetailData?>(null) }
    var loaded by remember(sessionId) { mutableStateOf(false) }
    var failed by remember(sessionId) { mutableStateOf(false) }
    var retry by remember(sessionId) { mutableStateOf(0) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(sessionId, revision, retry, resumed) {
        try { data = viewModel.sessionById(sessionId); failed = false; loaded = true }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { failed = true; loaded = true }
    }
    androidx.compose.runtime.key(sessionId) {
        val d = data
        if (!loaded || failed || d == null) {
            androidx.compose.foundation.layout.Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                ScrollablePage {
                SectionCard {
                    Text(stringResource(when {
                        !loaded -> R.string.msg_reading_battery
                        failed -> R.string.session_detail_load_failed
                        else -> R.string.history_record_removed
                    }), style = AppTextStyles.body, color = c.onSurfaceVar)
                    if (failed) FineAction(stringResource(R.string.session_detail_retry), { retry++ })
                }
                }
            }
        } else {
        AdaptivePage(modifier, maxColumns = 1) {
            val isCharge = d.session.type == SessionEntity.TYPE_CHARGE
            item("section-1") {
            SectionCard {
                SessionCardHeader(d.session, isCharge)
            }
            }
            item("section-2") {
            SectionCard {
                SectionLabel(stringResource(if (isCharge) R.string.session_health_assessment else R.string.battery_profiles))
                d.profile?.let { Text(profileName(it), color = c.onSurface, style = AppTextStyles.value) }
                if (isCharge) {
                    val quality = d.quality
                    val measurement = remember(quality?.evidence) {
                        quality?.takeIf { it.eligible && it.version >= 2 }?.let {
                            com.abanana.abattery.data.health.ChargeMeasurement.fromEvidence(it.evidence)
                        }
                    }
                    val partial = measurement?.isPartial(d.session) == true
                    Text(stringResource(if (quality == null) R.string.estimate_unreviewed else if (quality.eligible)
                        if (partial) R.string.estimate_included_segment else R.string.estimate_included
                        else R.string.estimate_excluded), color = when {
                            quality == null -> c.onSurfaceVar
                            quality.eligible -> c.primaryGreen
                            else -> c.secondary
                        }, style = AppTextStyles.body)
                    measurement?.let { m ->
                        FeatureInfoRow(stringResource(R.string.estimate_segment_soc), "${m.startSoc}% → ${m.endSoc}%")
                        Text("${formatTimestamp(m.startTs)} → ${formatTimestamp(m.endTs)}", color = c.onSurfaceVar, style = AppTextStyles.supporting)
                        FeatureInfoRow(stringResource(R.string.estimate_segment_charge), "%.1f mAh".format(m.mahDelta))
                        FeatureInfoRow(stringResource(R.string.estimate_segment_capacity), "${m.capacityMah} mAh")
                        if (partial) Text(stringResource(R.string.estimate_segment_notice), color = c.onSurfaceVar, style = AppTextStyles.supporting)
                    }
                    d.session.healthDesignMah?.let { FeatureInfoRow(stringResource(R.string.profile_capacity), "$it mAh") }
                    quality?.let { q ->
                        val reasons = remember(q.reasonCodes) { SessionQualityReason.decode(q.reasonCodes) }
                        if (q.eligible && q.reasonCodes.isNotEmpty()) Text(stringResource(R.string.estimate_segment_anomalies), color = c.onSurfaceVar, style = AppTextStyles.body)
                        if (!q.eligible) reasons.firstOrNull()?.let {
                            Text(stringResource(qualityReasonRes(it)), color = c.onSurfaceVar, style = AppTextStyles.body)
                        }
                        ExpandableSection(stringResource(R.string.estimate_measurement_basis)) {
                            reasons.forEach { Text(stringResource(qualityReasonRes(it)), color = c.onSurfaceVar, style = AppTextStyles.body) }
                            FeatureInfoRow(stringResource(R.string.estimate_coverage), "%.1f%%".format(q.coverageRatio * 100))
                            FeatureInfoRow(stringResource(R.string.estimate_weight), "%.2f".format(measurement?.weight ?: com.abanana.abattery.data.health.HealthSnapshot.weight(d.session)))
                            Text(stringResource(R.string.estimate_version, q.version), color = c.onSurfaceVar, style = AppTextStyles.supporting)
                            FeatureInfoRow(stringResource(R.string.estimate_evaluated_at), formatTimestamp(q.evaluatedAtMs))
                            Text(stringResource(R.string.estimate_measurement_method), color = c.onSurfaceVar, style = AppTextStyles.body)
                            val evidence = remember(q.evidence) { runCatching { org.json.JSONObject(q.evidence) }.getOrNull() }
                            evidence?.optLong("maxGapMs")?.let { gap -> FeatureInfoRow(stringResource(R.string.estimate_gap), stringResource(R.string.setting_seconds, (gap / 1000).toInt())) }
                            evidence?.optJSONArray("events")?.let { events ->
                                if (events.length() > 0) Text(stringResource(R.string.estimate_evidence), color = c.onSurfaceVar, style = AppTextStyles.body)
                                for (index in 0 until events.length()) {
                                    val event = events.optJSONObject(index) ?: continue
                                    val na = stringResource(R.string.value_na)
                                    fun amount(key: String) = if (event.isNull(key)) na else "%.1f".format(event.optLong(key) / 1000f)
                                    fun soc(key: String) = if (event.isNull(key)) na else "${event.optInt(key)}%"
                                    fun time(key: String) = java.time.Instant.ofEpochMilli(event.optLong(key)).atZone(java.time.ZoneId.systemDefault())
                                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                                    Text(stringResource(R.string.estimate_counter_event, time("fromTs"), time("toTs"),
                                        amount("fromCounterUah"), amount("toCounterUah"), soc("fromSoc"), soc("toSoc")), color = c.onSurfaceVar, style = AppTextStyles.supporting)
                                }
                            }
                        }
                    }
                }
            }
            }
            item("section-3") {
            SectionCard {
                SectionLabel(
                    stringResource(if (isCharge) R.string.section_charge_history else R.string.section_discharge_history),
                )
                Spacer(Modifier.height(UiSpacing.row))
                SessionCurves(d.session, d.detail)
            }
            }
            item("section-4") {
            SectionCard {
                SectionLabel(stringResource(R.string.session_stats_title))
                Spacer(Modifier.height(UiSpacing.row))
                SessionStatGrid(d.session, d.detail, isCharge)
                Spacer(Modifier.height(UiSpacing.item))
                InfoRow(
                    stringResource(R.string.session_soc_change),
                    "${d.session.startSoc?.let { "$it%" } ?: stringResource(R.string.value_na)} → " +
                        (d.session.endSoc?.let { "$it%" } ?: stringResource(R.string.value_na)),
                )
                if (d.session.startCounterUah != null && d.session.endCounterUah != null) {
                    Spacer(Modifier.height(UiSpacing.item))
                    InfoRow(
                        stringResource(R.string.session_counter_start),
                        "${d.session.startCounterUah!! / 1000} mAh",
                    )
                    InfoRow(
                        stringResource(R.string.session_counter_end),
                        "${d.session.endCounterUah!! / 1000} mAh",
                    )
                }
            }
            }
            if (d.detail.appUsages.isNotEmpty()) item("apps") { AppUsageCard(d.detail.appUsages, d.session) }
        }
        }
    }
}

@Composable
private fun AppUsageCard(usages: List<SessionAppUsageEntity>, session: SessionEntity) {
    val c = AppTheme.colors
    val pm = LocalContext.current.packageManager
    val summaries = remember(usages) {
        usages
            .groupBy { it.packageName }
            .map { (pkg, segments) ->
                val totalMs = segments.sumOf { (it.endOffsetMs - it.startOffsetMs).coerceAtLeast(0L) }
                val label = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Exception) {
                    pkg.substringAfterLast('.')
                }
                AppUsageSummary(label, pkg, totalMs)
            }
            .sortedByDescending { it.totalMs }
    }
    if (summaries.isEmpty()) return

    val endTs = session.endTs
    val durMs = ((endTs ?: System.currentTimeMillis()) - session.startTs).coerceAtLeast(0L)
    val covered = summaries.sumOf { it.totalMs }
    val coverage = if (durMs > 0) covered * 100 / durMs else 0L

    SectionCard {
        SectionHeader(label = { SectionLabel(stringResource(R.string.session_app_usage)) }, action = {
            Text(stringResource(R.string.app_usage_summary, summaries.size, coverage.toInt()),
                style = AppTextStyles.supporting, color = c.onSurfaceVar)
        })
        Spacer(Modifier.height(UiSpacing.item))
        summaries.forEachIndexed { index, s ->
            AppUsageRow(s)
            if (index != summaries.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = UiSpacing.row),
                    color = c.outlineVariant.copy(alpha = 0.15f),
                    thickness = UiSize.divider,
                )
            }
        }
    }
}

private data class AppUsageSummary(
    val label: String,
    val packageName: String,
    val totalMs: Long,
)

@Composable
private fun AppUsageRow(s: AppUsageSummary) {
    val minutes = ((s.totalMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    val duration = if (minutes >= 60) stringResource(R.string.app_usage_hour_min, minutes / 60, minutes % 60)
        else stringResource(R.string.app_usage_minutes, minutes)
    AppIdentityRow(s.packageName) {
        Text(s.label, style = AppTextStyles.value, color = AppTheme.colors.onSurface)
        ValueRow(s.packageName, duration,
            labelStyle = AppTextStyles.supporting)
    }
}
