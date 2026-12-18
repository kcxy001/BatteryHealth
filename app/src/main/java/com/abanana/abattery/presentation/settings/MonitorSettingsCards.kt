package com.abanana.abattery.presentation.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.abanana.abattery.R
import com.abanana.abattery.data.monitor.MonitorSettings
import com.abanana.abattery.presentation.components.*
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.UiSpacing
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun SamplingSettingsCard(
    settings: MonitorSettings,
    usedBytes: Long,
    busy: Boolean,
    onSave: (MonitorSettings) -> Unit,
) {
    SettingsSection(stringResource(R.string.sampling_interval_settings)) {
        NumericSetting(
            stringResource(R.string.sampling_charging), settings.chargeIntervalSec, 5..300, 5,
            MonitorSettings.DEFAULT.chargeIntervalSec, enabled = !busy,
            onSave = { onSave(settings.copy(chargeIntervalSec = it)) },
        )
        NumericSetting(
            stringResource(R.string.sampling_screen_on), settings.screenOnIntervalSec, 5..300, 5,
            MonitorSettings.DEFAULT.screenOnIntervalSec, enabled = !busy,
            onSave = { onSave(settings.copy(screenOnIntervalSec = it)) },
        )
        NumericSetting(
            stringResource(R.string.sampling_screen_off), settings.screenOffIntervalSec, 30..1800, 30,
            MonitorSettings.DEFAULT.screenOffIntervalSec, enabled = !busy,
            onSave = { onSave(settings.copy(screenOffIntervalSec = it)) },
        )
        SectionDivider()
        NumericSetting(
            stringResource(R.string.log_data_size), settings.logLimitMb, 1..10000, 1,
            MonitorSettings.DEFAULT.logLimitMb, unit = "MB", showSlider = false, enabled = !busy,
            onSave = { onSave(settings.copy(logLimitMb = it)) },
        )
        // Material progress semantics extend beyond its visible track.
        Spacer(Modifier.height(UiSpacing.section))
        val limit = settings.logLimitBytes
        SettingsStorageUsage(
            progress = (usedBytes.toDouble() / limit).toFloat(),
            usedText = stringResource(R.string.log_used, formatMegabytes(usedBytes)),
            availableText = stringResource(
                if (usedBytes > limit) R.string.log_exceeded else R.string.log_remaining,
                formatMegabytes(abs(limit - usedBytes)),
            ),
            overLimit = usedBytes > limit,
        )
        Spacer(Modifier.height(UiSpacing.item))
        Text(stringResource(R.string.sampling_notice), style = AppTextStyles.supporting, color = AppTheme.colors.onSurfaceVar)
    }
}

@Composable
internal fun BatteryAlertsCard(
    settings: MonitorSettings,
    busy: Boolean,
    notificationsAvailable: Boolean,
    collectionEnabled: Boolean,
    onSave: (MonitorSettings) -> Unit,
    onEnable: (MonitorSettings) -> Unit,
    onNotificationSettings: () -> Unit,
) {
    val c = AppTheme.colors
    SettingsSection(stringResource(R.string.monitor_alert_settings)) {
        SwitchRow(stringResource(R.string.charge_alert), settings.chargeAlertEnabled, enabled = !busy,
            onChange = {
                val next = settings.copy(chargeAlertEnabled = it)
                if (it) onEnable(next) else onSave(next)
            })
        NumericSetting(
            stringResource(R.string.charge_alert_threshold), settings.chargeAlertPercent, 1..100, 1, null,
            unit = "%", enabled = settings.chargeAlertEnabled && !busy,
            onSave = { onSave(settings.copy(chargeAlertPercent = it)) },
        )
        SectionDivider()
        SwitchRow(stringResource(R.string.temperature_alert), settings.temperatureAlertEnabled, enabled = !busy,
            onChange = {
                val next = settings.copy(temperatureAlertEnabled = it)
                if (it) onEnable(next) else onSave(next)
            })
        NumericSetting(
            stringResource(R.string.temperature_below), settings.lowTemperatureC, -40..settings.highTemperatureC - 1, 1, null,
            unit = "°C", showSlider = false, enabled = settings.temperatureAlertEnabled && !busy,
            onSave = { onSave(settings.copy(lowTemperatureC = it)) },
        )
        NumericSetting(
            stringResource(R.string.temperature_above), settings.highTemperatureC, settings.lowTemperatureC + 1..100, 1, null,
            unit = "°C", showSlider = false, enabled = settings.temperatureAlertEnabled && !busy,
            onSave = { onSave(settings.copy(highTemperatureC = it)) },
        )
        if (settings.chargeAlertEnabled || settings.temperatureAlertEnabled) {
            if (!notificationsAvailable || !collectionEnabled) Spacer(Modifier.height(UiSpacing.item))
            if (!notificationsAvailable) {
                Text(stringResource(R.string.alerts_notifications_unavailable), style = AppTextStyles.body, color = c.secondary)
                FineAction(stringResource(R.string.alerts_open_settings), onNotificationSettings)
            }
            if (!collectionEnabled) Text(stringResource(R.string.alerts_sampling_stopped), style = AppTextStyles.body, color = c.onSurfaceVar)
        }
    }
}

@Composable
internal fun BatteryProfilesCard(onProfiles: () -> Unit) {
    SettingsSection {
        SettingsNavigationRow(stringResource(R.string.battery_profiles), onProfiles)
    }
}

private fun formatMegabytes(bytes: Long): String = String.format(Locale.getDefault(), "%.1f", bytes / 1_000_000.0)
