package com.abanana.abattery.presentation.battery

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abanana.abattery.R
import com.abanana.abattery.data.health.DrainEstimator
import com.abanana.abattery.domain.model.BatteryChargeStatus
import com.abanana.abattery.presentation.components.SectionCard
import com.abanana.abattery.presentation.components.SectionLabel
import com.abanana.abattery.ui.theme.*
import com.abanana.abattery.presentation.components.*
import kotlin.math.roundToInt

@Composable
fun BatteryLifeScreen(
    onBack: () -> Unit,
    viewModel: BatteryViewModel = hiltViewModel(LocalContext.current as ComponentActivity),
) {
    BatteryLifecycleEffect(viewModel)
    val c = AppTheme.colors
    val forecast by viewModel.forecast.collectAsStateWithLifecycle()
    val info by viewModel.batteryStatus.collectAsStateWithLifecycle()
    val appPower by viewModel.appPower.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        FeatureTopBar(stringResource(R.string.battery_life_detail_title), onBack, adaptive = true)
        AdaptivePage(Modifier.weight(1f)) {
            val drain = forecast.drain
            val screenOnHours = forecast.screenOnHours
            val standbyHours = forecast.standbyHours

            item("life-1") {
            SectionCard {
                SectionLabel(stringResource(R.string.life_section_screen_on))
                Spacer(Modifier.height(UiSpacing.row))
                EnduranceHeadline(
                    hint = stringResource(R.string.life_current_soc_screen_on),
                    hours = forecast.remainingScreenOnHours,
                )
                Spacer(Modifier.height(UiSpacing.item))
                StatLine(stringResource(R.string.life_full_screen_on), screenOnHours?.let { formatLifeSpan(it) } ?: stringResource(R.string.life_learning))
                drain.screenOnMahPerH?.let {
                    Spacer(Modifier.height(UiSpacing.item))
                    StatLine(
                        label = stringResource(R.string.life_screen_on_rate),
                        value = stringResource(R.string.life_drain_rate_value, it.roundToInt()),
                    )
                }
            }
            }

            item("life-2") {
            SectionCard {
                SectionLabel(stringResource(R.string.life_section_standby))
                Spacer(Modifier.height(UiSpacing.row))
                EnduranceHeadline(
                    hint = stringResource(R.string.life_current_soc_standby),
                    hours = forecast.remainingStandbyHours,
                )
                Spacer(Modifier.height(UiSpacing.item))
                StatLine(stringResource(R.string.life_standby_caption), standbyHours?.let { formatLifeSpan(it) } ?: stringResource(R.string.life_learning))
                drain.screenOffMahPerH?.let {
                    Spacer(Modifier.height(UiSpacing.item))
                    StatLine(
                        label = stringResource(R.string.life_screen_off_rate),
                        value = stringResource(R.string.life_drain_rate_value, it.roundToInt()),
                    )
                }
            }
            }

            item("evidence") { SectionCard {
                com.abanana.abattery.presentation.settings.ForecastEvidenceDetails(
                    stringResource(R.string.life_prediction_basis), forecast.evidence)
            } }

            if (info?.isCharging == true) {
                item("charge-remaining") {
                SectionCard {
                    SectionLabel(stringResource(R.string.life_time_to_full_hint))
                    Text(when {
                        info?.chargeStatus == BatteryChargeStatus.FULL -> stringResource(R.string.status_full)
                        forecast.fullSoon -> stringResource(R.string.life_time_to_full_soon)
                        forecast.minutesToFull != null -> formatLifeHours(forecast.minutesToFull!! / 60f)
                        else -> stringResource(R.string.life_learning)
                    }, style = AppTextStyles.hero, color = c.onSurface)
                    com.abanana.abattery.presentation.settings.ForecastEvidenceDetails(
                        stringResource(R.string.life_charge_basis), forecast.chargeEvidence,
                        showInsufficient = !forecast.fullSoon && info?.chargeStatus != BatteryChargeStatus.FULL)
                }
                }
            }

            item("life-4") {
            SectionCard {
                SectionLabel(stringResource(R.string.life_section_apps))
                Spacer(Modifier.height(UiSpacing.row))
                val apps = appPower
                when {
                    apps.isEmpty() -> Text(
                        text = stringResource(R.string.life_apps_need_data),
                        style = AppTextStyles.body,
                        color = c.onSurfaceVar,
                    )
                    else -> {
                        apps.take(8).forEachIndexed { index, stat ->
                            AppPowerRow(stat)
                            if (index != minOf(apps.size, 8) - 1) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = UiSpacing.row),
                                    color = c.outlineVariant.copy(alpha = 0.15f),
                                    thickness = UiSize.divider,
                                )
                            }
                        }
                        Spacer(Modifier.height(UiSpacing.inline))
                        Text(
                            text = stringResource(R.string.life_apps_hint),
                            style = AppTextStyles.supporting,
                            color = c.onSurfaceVar,
                        )
                    }
                }
            }
            }

        }
    }
}

@Composable
private fun EnduranceHeadline(hint: String, hours: Float?) {
    val c = AppTheme.colors
    Text(
        text = hint,
        style = AppTextStyles.supporting,
        color = c.onSurfaceVar,
    )
    Spacer(Modifier.height(UiSpacing.inline))
    Text(
        text = hours?.let { formatLifeSpan(it) } ?: stringResource(R.string.life_learning),
        style = AppTextStyles.hero,
        color = c.onSurface,
    )
}

@Composable
private fun StatLine(label: String, value: String) { ValueRow(label, value) }

@Composable
private fun AppPowerRow(stat: DrainEstimator.AppPowerStat) {
    val context = LocalContext.current
    val label = remember(stat.packageName, context) {
        runCatching { context.packageManager.getApplicationLabel(
            context.packageManager.getApplicationInfo(stat.packageName, 0)).toString() }
            .getOrElse { stat.packageName.substringAfterLast('.') }
    }
    AppIdentityRow(stat.packageName, trailing = {
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.life_app_full_charge),
                style = AppTextStyles.supporting, color = AppTheme.colors.onSurfaceVar,
                textAlign = TextAlign.End)
            Text(stat.fullChargeHours?.let { formatLifeSpan(it) } ?: stringResource(R.string.value_na),
                style = AppTextStyles.value, color = AppTheme.colors.primaryGreen,
                textAlign = TextAlign.End)
        }
    }) {
        Text(label, style = AppTextStyles.value, color = AppTheme.colors.onSurface)
        Text(stringResource(R.string.life_drain_rate_value, stat.avgMahPerH.roundToInt()),
            style = AppTextStyles.supporting, color = AppTheme.colors.onSurfaceVar)
    }
}

@Composable
internal fun formatLifeSpan(hours: Float): String =
    if (hours >= 48f) {
        var d = (hours / 24f).toInt()
        var h = (hours - d * 24f).roundToInt()
        if (h == 24) {
            d += 1
            h = 0
        }
        stringResource(R.string.life_days_value, d, h)
    } else {
        formatLifeHours(hours)
    }
