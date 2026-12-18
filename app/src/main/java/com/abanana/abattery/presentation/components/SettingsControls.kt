package com.abanana.abattery.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import com.abanana.abattery.R
import com.abanana.abattery.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun SettingsSection(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    SectionCard {
        if (title != null) {
            SectionLabel(title)
            Spacer(Modifier.height(UiSpacing.item))
        }
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsActions(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(UiSpacing.item),
        verticalArrangement = Arrangement.spacedBy(UiSpacing.inline),
    ) { content() }
}

@Composable
fun SettingsNavigationRow(label: String, onClick: () -> Unit) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = UiSize.touchTarget)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(UiSpacing.section),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = AppTextStyles.action, color = c.primaryGreen)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(UiSize.icon), tint = c.onSurfaceVar)
    }
}

@Composable
fun ExpandableSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val c = AppTheme.colors
    val state = stringResource(if (expanded) R.string.details_expanded else R.string.details_collapsed)
    Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = UiSize.touchTarget)
                .semantics { stateDescription = state }
                .clickable(role = Role.Button, onClick = { expanded = !expanded }),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.item),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = AppTextStyles.action, color = c.primaryGreen)
            Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                null, Modifier.size(UiSize.icon), tint = c.onSurfaceVar)
        }
        if (expanded) content()
    }
}

@Composable
fun SettingsFeedback(busy: Boolean, message: String?) {
    if (busy || message != null) {
        Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
            if (busy) Text(stringResource(R.string.feature_working), style = AppTextStyles.body, color = AppTheme.colors.onSurfaceVar)
            message?.let { Text(it, style = AppTextStyles.body, color = AppTheme.colors.onSurface) }
        }
    }
}

@Composable
fun SettingsStorageUsage(progress: Float, usedText: String, availableText: String, overLimit: Boolean) {
    val c = AppTheme.colors
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(UiSize.progress),
        color = c.primaryGreen,
        trackColor = c.surfaceHighest,
    )
    Spacer(Modifier.height(UiSpacing.row))
    ResponsivePair(first = { modifier ->
        Text(usedText, modifier, style = AppTextStyles.supporting, color = c.onSurfaceVar)
    }, second = { modifier ->
        Text(availableText, modifier,
            style = if (overLimit) AppTextStyles.body else AppTextStyles.supporting,
            color = if (overLimit) c.secondary else c.onSurfaceVar)
    })
}

@Composable
fun NumericSetting(
    label: String,
    value: Int,
    range: IntRange,
    step: Int,
    default: Int?,
    unit: String? = null,
    showSlider: Boolean = true,
    enabled: Boolean = true,
    onSave: (Int) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val valueLabel = if (unit == null) stringResource(R.string.setting_seconds, value) else "$value $unit"
    val defaultLabel = stringResource(R.string.setting_restore_default)
    SettingHeader(label, if (default == null) listOf(valueLabel) else listOf(valueLabel, defaultLabel)) {
        FineAction(valueLabel, { editing = true }, enabled = enabled)
        if (default != null) FineAction(defaultLabel, { onSave(default) }, enabled = enabled)
    }
    if (editing) NumericDialog(
        label, value, range, step, default,
        showSlider = showSlider,
        enabled = enabled,
        onDismiss = { editing = false },
        onSave = { editing = false; onSave(it) },
    )
}

@Composable
fun NumericDialog(
    label: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    default: Int? = null,
    showSlider: Boolean = false,
    enabled: Boolean = true,
    alternativeValue: Int? = null,
    alternativeLabel: String? = null,
    supportingText: String? = null,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var alternative by rememberSaveable { mutableStateOf(alternativeValue != null && value == alternativeValue) }
    var input by rememberSaveable {
        val initial = if (alternativeValue != null && value == alternativeValue) default ?: range.first else value
        mutableStateOf(initial.toString())
    }
    val number = input.toIntOrNull()
    val valid = alternative || (number != null && number in range && (number - range.first) % step == 0)
    AdaptiveDialog(
        onDismissRequest = onDismiss,
        title = { Text(label, style = AppTextStyles.pageTitle, color = AppTheme.colors.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
                OutlinedTextField(
                    input, { input = it },
                    singleLine = true, isError = !valid, enabled = enabled && !alternative,
                    textStyle = AppTextStyles.body,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.setting_range, range.first, range.last, step), style = AppTextStyles.body)
                supportingText?.let { Text(it, style = AppTextStyles.body, color = AppTheme.colors.onSurfaceVar) }
                if (alternativeValue != null && alternativeLabel != null) {
                    SwitchRow(alternativeLabel, alternative, enabled = enabled, onChange = { alternative = it })
                }
                if (showSlider) FineSlider(
                    value = (number ?: value).coerceIn(range).toFloat(),
                    range = range.first.toFloat()..range.last.toFloat(),
                    label = label,
                    step = step.toFloat(),
                    onChange = { input = it.roundToInt().toString() },
                    enabled = enabled,
                )
                default?.let { FineAction(stringResource(R.string.setting_restore_default), { input = it.toString(); alternative = false }, enabled = enabled) }
            }
        },
        confirmButton = { FineAction(stringResource(R.string.setting_save), {
            (if (alternative) alternativeValue else number)?.let(onSave)
        }, enabled = enabled && valid) },
        dismissButton = { FineAction(stringResource(R.string.setting_cancel), onDismiss) },
    )
}
