package com.abanana.abattery.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.abanana.abattery.R
import com.abanana.abattery.data.health.HealthChartColors
import com.abanana.abattery.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun ChartColorSetting(label: String, value: String?, defaultColor: Color, onSave: (String?) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val valueLabel = value ?: stringResource(R.string.chart_color_default)
    val reset = stringResource(R.string.setting_restore_default)
    SettingHeader(label, listOf(valueLabel, reset)) {
        FineAction(valueLabel, { editing = true })
        FineAction(reset, { onSave(null) }, enabled = value != null)
    }
    if (editing) ChartColorDialog(label, value, defaultColor, { editing = false }) {
        onSave(it)
        editing = false
    }
}

@Composable
private fun ChartColorDialog(label: String, value: String?, defaultColor: Color,
    onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var useDefault by rememberSaveable { mutableStateOf(value == null) }
    var input by rememberSaveable { mutableStateOf(value ?: HealthChartColors.hex(defaultColor.toArgb())) }
    val argb = HealthChartColors.argb(input)
    val preview = if (useDefault) defaultColor else argb?.let { Color(it) } ?: defaultColor
    val c = AppTheme.colors
    LaunchedEffect(defaultColor) { if (useDefault) input = HealthChartColors.hex(defaultColor.toArgb()) }
    AdaptiveDialog(onDismissRequest = onDismiss,
        title = { Text(label, style = AppTextStyles.pageTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
                Box(Modifier.fillMaxWidth().height(UiSize.touchTarget).background(preview, UiShapes.chart)
                    .border(UiChartGeometry.gridLine, c.outline, UiShapes.chart))
                OutlinedTextField(input, { input = it; useDefault = false }, singleLine = true,
                    label = { Text(stringResource(R.string.chart_color_hex), style = AppTextStyles.body) },
                    textStyle = AppTextStyles.body, isError = argb == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.fillMaxWidth())
                if (argb == null) Text(stringResource(R.string.chart_color_invalid), style = AppTextStyles.body, color = c.error)
                listOf(R.string.chart_color_red to 16, R.string.chart_color_green to 8, R.string.chart_color_blue to 0).forEach { (name, shift) ->
                    val channel = preview.toArgb().ushr(shift) and 255
                    val title = stringResource(name)
                    ValueRow(title, channel.toString())
                    FineSlider(channel.toFloat(), 0f..255f, step = 1f, label = title, onChange = { next ->
                        val color = (preview.toArgb() and (255 shl shift).inv()) or (next.roundToInt().coerceIn(0, 255) shl shift)
                        input = HealthChartColors.hex(color)
                        useDefault = false
                    })
                }
                FineAction(stringResource(R.string.setting_restore_default), {
                    useDefault = true
                    input = HealthChartColors.hex(defaultColor.toArgb())
                })
            }
        },
        confirmButton = { FineAction(stringResource(R.string.setting_save), { onSave(if (useDefault) null else HealthChartColors.normalize(input)) },
            enabled = argb != null) },
        dismissButton = { FineAction(stringResource(R.string.setting_cancel), onDismiss) })
}
