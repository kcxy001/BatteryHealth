package com.abanana.abattery.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import com.abanana.abattery.ui.theme.*

@Composable
fun ValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    labelStyle: TextStyle = AppTextStyles.body,
    valueStyle: TextStyle = AppTextStyles.value,
    labelColor: Color = AppTheme.colors.onSurfaceVar,
    valueColor: Color = AppTheme.colors.onSurface,
    valueMaxLines: Int = Int.MAX_VALUE,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = UiSpacing.row)) {
        val labelWidth = measurer.measure(label, labelStyle, softWrap = false).size.width
        val valueWidth = measurer.measure(value, valueStyle, softWrap = false).size.width
        val fits = labelWidth + valueWidth + with(density) { UiSpacing.section.toPx() } <= constraints.maxWidth
        if (fits) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UiSpacing.section)) {
                Text(label, Modifier.weight(1f).alignByBaseline(), style = labelStyle, color = labelColor)
                Text(value, Modifier.alignByBaseline(), style = valueStyle, color = valueColor,
                    textAlign = TextAlign.End, maxLines = valueMaxLines)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
                Text(label, style = labelStyle, color = labelColor)
                Text(value, Modifier.fillMaxWidth(), style = valueStyle, color = valueColor, textAlign = TextAlign.End)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SectionHeader(label: @Composable () -> Unit, action: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
        Box(Modifier.align(Alignment.CenterVertically)) { label() }
        Box(Modifier.align(Alignment.CenterVertically)) { action() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingHeader(label: String, actionLabels: List<String>, actions: @Composable () -> Unit) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labelWidth = measurer.measure(label, AppTextStyles.body, softWrap = false).size.width
        val actionWidth = actionLabels.sumOf { text ->
            maxOf(measurer.measure(text, AppTextStyles.action, softWrap = false).size.width.toDouble() +
                with(density) { (UiSpacing.section * 2).toPx() }, with(density) { ButtonDefaults.MinWidth.toPx() }.toDouble())
        }
        val gaps = with(density) { (UiSpacing.item * actionLabels.size).toPx() }
        if (labelWidth + actionWidth + gaps > constraints.maxWidth) {
            Column(Modifier.fillMaxWidth()) {
                Text(label, Modifier.padding(vertical = UiSpacing.row),
                    style = AppTextStyles.body, color = AppTheme.colors.onSurface)
                FlowRow(Modifier.fillMaxWidth().heightIn(min = UiSize.touchTarget), horizontalArrangement = Arrangement.spacedBy(UiSpacing.item, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) { actions() }
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = UiSize.touchTarget),
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.item), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = AppTextStyles.body, color = AppTheme.colors.onSurface)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.item), verticalAlignment = Alignment.CenterVertically) { actions() }
            }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().heightIn(min = UiSize.touchTarget)
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(UiSpacing.item), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = AppTextStyles.body, color = AppTheme.colors.onSurface)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun ResponsivePair(modifier: Modifier = Modifier, first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth / fontScale < UiLayout.pairMinWidth) {
            Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.page), verticalAlignment = Alignment.CenterVertically) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun SectionDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier.padding(vertical = UiSpacing.item),
        color = AppTheme.colors.outlineVariant.copy(alpha = 0.3f), thickness = UiSize.divider)
}

@Composable
fun ScrollablePage(modifier: Modifier = Modifier, scrollState: androidx.compose.foundation.ScrollState = androidx.compose.foundation.rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.widthIn(max = UiLayout.contentMaxWidth).fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .verticalScroll(scrollState).padding(horizontal = UiSpacing.page, vertical = UiSpacing.item),
        verticalArrangement = Arrangement.spacedBy(UiSpacing.section), content = content)
}
