package com.abanana.abattery.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import com.abanana.abattery.R
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.UiSize
import com.abanana.abattery.ui.theme.UiSpacing
import com.abanana.abattery.ui.theme.UiLayout
import kotlin.math.roundToInt

/** Small visible thumb, 48 dp gesture and accessibility target. */
@Composable
fun FineSlider(value: Float, range: ClosedFloatingPointRange<Float>,
    label: String, onChange: (Float) -> Unit, modifier: Modifier = Modifier,
    step: Float = 1f, onFinished: () -> Unit = {},
    enabled: Boolean = true, vertical: Boolean = false) {
    val c = AppTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl && !vertical
    val currentChange by rememberUpdatedState(onChange)
    val currentFinished by rememberUpdatedState(onFinished)
    fun normalized(v: Float) = (range.start + ((v - range.start) / step).roundToInt() * step).coerceIn(range.start, range.endInclusive)
    val span = (range.endInclusive - range.start).coerceAtLeast(1f)
    Canvas(modifier.then(if (vertical) Modifier.width(UiSize.touchTarget).fillMaxHeight() else Modifier.fillMaxWidth().height(UiSize.touchTarget))
        .semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value, range)
            if (!enabled) disabled()
            setProgress { target -> if (enabled) { currentChange(normalized(target)); currentFinished(); true } else false }
        }
        .pointerInput(range, enabled, vertical, step, rtl) {
            if (!enabled) return@pointerInput
            detectTapGestures { point ->
                val length = if (vertical) size.height.toFloat() else size.width.toFloat()
                val edge = UiSize.sliderThumb.toPx()
                val fraction = (((if (vertical) point.y else point.x) - edge) / (length - edge * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
                currentChange(normalized(range.start + span * if (rtl) 1f - fraction else fraction)); currentFinished()
            }
        }
        .pointerInput(range, enabled, vertical, step, rtl) {
            if (!enabled) return@pointerInput
            val drag: (androidx.compose.ui.input.pointer.PointerInputChange, Float) -> Unit = { change, _ ->
                change.consume()
                val length = if (vertical) size.height.toFloat() else size.width.toFloat()
                val edge = UiSize.sliderThumb.toPx()
                val fraction = (((if (vertical) change.position.y else change.position.x) - edge) / (length - edge * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
                currentChange(normalized(range.start + span * if (rtl) 1f - fraction else fraction))
            }
            if (vertical) detectVerticalDragGestures(onDragEnd = { currentFinished() }, onDragCancel = { currentFinished() }, onVerticalDrag = drag)
            else detectHorizontalDragGestures(onDragEnd = { currentFinished() }, onDragCancel = { currentFinished() }, onHorizontalDrag = drag)
        }) {
        val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
        val edge = UiSize.sliderThumb.toPx()
        val a = if (vertical) Offset(size.width / 2, edge) else Offset(if (rtl) size.width - edge else edge, size.height / 2)
        val b = if (vertical) Offset(size.width / 2, size.height - edge) else Offset(if (rtl) edge else size.width - edge, size.height / 2)
        val thumb = a + (b - a) * fraction
        val alpha = if (enabled) 1f else .35f
        drawLine(c.outlineVariant.copy(alpha = .4f), a, b, UiSize.sliderTrack.toPx(), StrokeCap.Round)
        drawLine(c.primaryGreen.copy(alpha = alpha), a, thumb, UiSize.sliderTrack.toPx(), StrokeCap.Round)
        drawCircle(c.primaryGreen.copy(alpha = alpha), UiSize.sliderThumb.toPx(), thumb)
    }
}

@Composable
fun FeatureTopBar(title: String, onBack: () -> Unit, adaptive: Boolean = false, contentColumns: Int? = null) {
    val c = AppTheme.colors
    val columns = contentColumns ?: if (adaptive) adaptiveColumns() else 1
    Box(Modifier.zIndex(UiLayout.fixedBarZIndex)
        .semantics { isTraversalGroup = true; traversalIndex = UiLayout.fixedBarTraversalIndex }
        .fillMaxWidth().statusBarsPadding()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), contentAlignment = Alignment.Center) {
    Row(Modifier.then(if (adaptive) Modifier.adaptiveContentWidth(columns) else Modifier.fillMaxWidth())
        .heightIn(min = UiSize.toolbar).padding(horizontal = UiSpacing.item, vertical = UiSpacing.row), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = c.onSurface) }
        Text(title, color = c.onSurface, style = AppTextStyles.pageTitle, modifier = Modifier.weight(1f))
    }
    }
}

@Composable
fun FineAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick, modifier.heightIn(min = UiSize.touchTarget), enabled = enabled,
        contentPadding = PaddingValues(horizontal = UiSpacing.section, vertical = UiSpacing.inline),
        colors = ButtonDefaults.textButtonColors(contentColor = AppTheme.colors.primaryGreen)) {
        Text(label, style = AppTextStyles.action)
    }
}

@Composable
fun FeatureInfoRow(label: String, value: String) {
    ValueRow(label, value)
}
