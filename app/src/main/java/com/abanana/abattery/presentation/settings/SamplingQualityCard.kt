package com.abanana.abattery.presentation.settings

import android.os.Build
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.abanana.abattery.R
import com.abanana.abattery.data.diagnostics.CollectionQualitySnapshot
import com.abanana.abattery.data.diagnostics.CurrentAvailability
import com.abanana.abattery.data.diagnostics.SamplingDiagnostics
import com.abanana.abattery.data.monitor.MonitorSettings
import com.abanana.abattery.presentation.components.*
import com.abanana.abattery.presentation.history.formatGapSec
import com.abanana.abattery.ui.theme.*

@Composable
internal fun SamplingQualityCard(snapshot: CollectionQualitySnapshot?, diagnostics: SamplingDiagnostics.Snapshot,
    enabled: Boolean, settings: MonitorSettings, settingsChangedAt: Long?) {
    val context = LocalContext.current
    val build = remember(context) {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        "${info.versionName} ($code)"
    }
    var window by rememberSaveable { mutableIntStateOf(0) }
    val c = AppTheme.colors
    val na = stringResource(R.string.value_na)
    SettingsSection(stringResource(R.string.collection_quality_title)) {
        FeatureInfoRow(stringResource(R.string.collection_switch), stringResource(if (enabled) R.string.collection_enabled else R.string.collection_disabled))
        FeatureInfoRow(stringResource(R.string.collection_last_sample), snapshot?.lastSampleMs?.let(::formatTimestamp) ?: na)
        SettingsActions {
            listOf(R.string.collection_24h, R.string.collection_7d).forEachIndexed { index, title ->
                FilterChip(window == index, { window = index }, label = { Text(stringResource(title), style = AppTextStyles.action) })
            }
        }
        val summary = snapshot?.windows?.getOrNull(window)
        if (summary == null) Text(stringResource(R.string.collection_not_ready), style = AppTextStyles.body, color = c.onSurfaceVar)
        else {
            FeatureInfoRow(stringResource(R.string.collection_valid_count), "${summary.valid} / ${summary.total}")
            FeatureInfoRow(stringResource(R.string.collection_longest_gap), formatGapSec(summary.longestGapSec.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
            summary.modes.forEach { mode ->
                SectionDivider()
                SectionLabel(stringResource(when (mode.mode) {
                    0 -> R.string.sampling_charging
                    1 -> R.string.sampling_screen_on
                    else -> R.string.sampling_screen_off
                }))
                FeatureInfoRow(stringResource(R.string.collection_valid_count), "${mode.valid} / ${mode.total}")
                val median = mode.p50Sec?.let(::formatGapSec) ?: na
                val p90 = mode.p90Sec?.let(::formatGapSec) ?: na
                Text(stringResource(R.string.collection_intervals, median, p90), style = AppTextStyles.body, color = c.onSurface)
                FeatureInfoRow(stringResource(R.string.collection_major_gaps), mode.majorGaps.toString())
                FeatureInfoRow(stringResource(R.string.collection_longest_gap), formatGapSec(mode.longestGapSec.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
            }
            Text(stringResource(R.string.collection_computed_at, formatTimestamp(snapshot.computedAtMs)),
                style = AppTextStyles.supporting, color = c.onSurfaceVar)
        }
        ExpandableSection(stringResource(R.string.collection_details)) {
            summary?.modes?.forEach { mode ->
                SectionLabel(stringResource(when (mode.mode) {
                    0 -> R.string.sampling_charging
                    1 -> R.string.sampling_screen_on
                    else -> R.string.sampling_screen_off
                }))
                listOf(R.string.collection_soc, R.string.collection_counter, R.string.collection_voltage,
                    R.string.collection_temperature, R.string.collection_current).forEachIndexed { index, title ->
                    val available = mode.availability[index]
                    val ratio = if (mode.total > 0) "%.1f%%".format(available * 100.0 / mode.total) else na
                    FeatureInfoRow(stringResource(title), "$available / ${mode.total} · $ratio")
                }
            }
            Text(stringResource(R.string.collection_method), style = AppTextStyles.body, color = c.onSurfaceVar)
            Text(stringResource(R.string.collection_gap_rule), style = AppTextStyles.body, color = c.onSurfaceVar)
            FeatureInfoRow(stringResource(R.string.collection_build), build)
            FeatureInfoRow(stringResource(R.string.collection_system), "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT} · ${Build.DISPLAY}")
            FeatureInfoRow(stringResource(R.string.collection_settings_changed), settingsChangedAt?.let(::formatTimestamp) ?: stringResource(R.string.collection_unknown))
            FeatureInfoRow(stringResource(R.string.collection_current_settings), "${settings.chargeIntervalSec} / ${settings.screenOnIntervalSec} / ${settings.screenOffIntervalSec} s")
            Text(stringResource(R.string.collection_old_settings_notice), style = AppTextStyles.body, color = c.onSurfaceVar)
            SectionLabel(stringResource(R.string.collection_new_current_reads))
            FeatureInfoRow(stringResource(R.string.collection_observed_since), diagnostics.firstObservedMs?.let(::formatTimestamp) ?: na)
            listOf(CurrentAvailability.AVAILABLE to R.string.collection_current_available,
                CurrentAvailability.BLIND_WINDOW to R.string.collection_current_blind,
                CurrentAvailability.NOT_PROVIDED to R.string.collection_current_missing,
                CurrentAvailability.READ_ERROR to R.string.collection_current_error,
                CurrentAvailability.INVALID to R.string.collection_current_invalid).forEach { (kind, title) ->
                FeatureInfoRow(stringResource(title), diagnostics.counts.getOrElse(kind.ordinal) { 0 }.toString())
            }
            Text(stringResource(R.string.collection_current_notice), style = AppTextStyles.body, color = c.onSurfaceVar)
        }
    }
}
