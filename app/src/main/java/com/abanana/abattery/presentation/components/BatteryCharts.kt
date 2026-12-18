package com.abanana.abattery.presentation.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import com.abanana.abattery.data.health.HealthChartWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import com.abanana.abattery.R
import com.abanana.abattery.data.health.ChartAnalysis
import com.abanana.abattery.domain.model.ChartRange
import com.abanana.abattery.domain.model.HealthPoint
import com.abanana.abattery.domain.model.TimePoint
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.UiSpacing
import com.abanana.abattery.ui.theme.UiSize
import com.abanana.abattery.ui.theme.UiShapes
import com.abanana.abattery.ui.theme.UiChartGeometry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeRangeSelector(range: ChartRange, onChange: (ChartRange) -> Unit) {
    val c = AppTheme.colors
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UiSpacing.row),
        verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
        ChartRange.entries.forEach { item ->
            FilterChip(selected = range == item, onClick = { onChange(item) }, label = {
                Text(stringResource(when (item) {
                    ChartRange.MINUTE -> R.string.chart_one_minute
                    ChartRange.TEN_MINUTES -> R.string.chart_ten_minutes
                    ChartRange.HOUR -> R.string.chart_one_hour
                    ChartRange.TWELVE_HOURS -> R.string.chart_twelve_hours
                }), style = AppTextStyles.action)
            }, colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = c.primaryGreen.copy(alpha = 0.16f),
                selectedLabelColor = c.primaryGreen, labelColor = c.onSurfaceVar,
            ))
        }
    }
}

@Composable
fun TimeRangeChart(
    points: List<TimePoint>, range: ChartRange, onRangeChange: (ChartRange) -> Unit,
    nowMs: Long, unit: String, modifier: Modifier = Modifier,
    color: Color = AppTheme.colors.primaryGreen, includeZero: Boolean = false,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UiSpacing.page)) {
        TimeRangeSelector(range, onRangeChange)
        BatteryTimeChart(points, range, nowMs, unit, color = color, includeZero = includeZero)
    }
}

@Composable
fun BatteryTimeChart(
    points: List<TimePoint>, range: ChartRange, nowMs: Long, unit: String,
    modifier: Modifier = Modifier, color: Color = AppTheme.colors.primaryGreen,
    includeZero: Boolean = false,
) {
    val start = nowMs - range.durationMs
    val visible = remember(points, start, nowMs) { points.filter { it.ts in start..nowMs } }
    val segments = remember(visible, start, nowMs) { ChartAnalysis.segments(visible).map { ChartAnalysis.reduce(it, start, nowMs, 80) } }
    var selectedTs by rememberSaveable(range) { mutableStateOf<Long?>(null) }
    val selected = visible.firstOrNull { it.ts == selectedTs && it.value != null }
    val bounds = remember(visible, includeZero, unit) {
        chartBounds(visible.mapNotNull { it.value }, includeZero, if (unit == "mA") 50f else 1f)
    }
    val description = stringResource(R.string.chart_accessibility, unit, visible.count { it.value != null })
    Column(modifier, verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
        ChartCanvas(segments, emptyList(), visible, start, nowMs, bounds, unit, color,
            selectedTs, { selectedTs = it }, false, description)
        if (visible.none { it.value != null }) {
            Text(stringResource(R.string.chart_no_data), color = AppTheme.colors.onSurfaceVar, style = AppTextStyles.supporting)
        } else {
            Text(selected?.let { "${formatChartDate(it.ts)} · ${formatChartValue(it.value!!, unit)}" }
                ?: stringResource(if (selectedTs == null) R.string.chart_touch_hint else R.string.chart_selection_unavailable),
                color = AppTheme.colors.onSurfaceVar, style = AppTextStyles.supporting)
        }
    }
}

@Composable
fun HealthHistoryChart(
    points: List<HealthPoint>, smoothingDays: Int, onSmoothingChange: (Int) -> Unit,
    nowMs: Long, onOpenSession: (Long) -> Unit,
    displayDays: Int = HealthChartWindow.DEFAULT_DAYS, onDisplayChange: (Int) -> Unit = {},
    measurementColor: Color = AppTheme.colors.healthMeasurement, fitColor: Color = AppTheme.colors.healthFit,
) {
    var editingRange by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    val displayStartMs = HealthChartWindow.displayStart(nowMs, displayDays)
    val visible = remember(points, displayStartMs, nowMs) {
        points.filter { it.ts in displayStartMs..nowMs }.sortedBy { it.ts }
    }
    val raw = remember(visible) { visible.map { TimePoint(it.ts, it.percent) } }
    val dots = remember(visible) { visible.map { TimePoint(it.ts, it.percent) to ChartAnalysis.opacity(it.weight) } }
    val smoothed = remember(points, displayStartMs, nowMs, smoothingDays, displayDays) {
        val fitInput = points.filter { it.ts in HealthChartWindow.queryStart(nowMs, displayDays, smoothingDays)..nowMs }
        if (smoothingDays == 0) emptyList()
        else ChartAnalysis.smooth(fitInput, smoothingDays).filter { it.ts in displayStartMs..nowMs }
    }
    val segments = remember(smoothed) { ChartAnalysis.segments(smoothed) }
    val earliest = visible.firstOrNull()?.ts ?: nowMs - 86_400_000L
    val latest = visible.lastOrNull()?.ts ?: nowMs
    val spread = (latest - earliest).coerceAtLeast(86_400_000L)
    val start = earliest - spread / 20
    val end = maxOf(latest, earliest + 86_400_000L) + spread / 20
    val bounds = remember(raw, smoothed) {
        chartBounds(raw.mapNotNull { it.value } + smoothed.mapNotNull { it.value }, false, 5f)
    }
    val selected = visible.firstOrNull { it.sessionId == selectedId }
    val c = AppTheme.colors
    val rangeText = if (displayDays == HealthChartWindow.ALL) stringResource(R.string.health_range_all)
        else stringResource(R.string.health_range_days, displayDays)
    SettingHeader(stringResource(R.string.health_display_range), listOf(rangeText + " · " + stringResource(R.string.health_range_adjust))) {
        FineAction(rangeText + " · " + stringResource(R.string.health_range_adjust), { editingRange = true })
    }
    if (editingRange) NumericDialog(stringResource(R.string.health_display_range), displayDays, 1..365,
        default = HealthChartWindow.DEFAULT_DAYS, alternativeValue = HealthChartWindow.ALL,
        alternativeLabel = stringResource(R.string.health_range_all),
        onDismiss = { editingRange = false }, onSave = { editingRange = false; onDisplayChange(it) })
    HealthLegend(smoothingDays > 0, measurementColor, fitColor)
    ChartCanvas(segments, dots, raw, start, end, bounds, "%", fitColor,
        selected?.ts, { ts -> selectedId = visible.firstOrNull { it.ts == ts }?.sessionId }, true,
        stringResource(R.string.chart_accessibility, "%", visible.size), dotColor = measurementColor)
    ValueRow(stringResource(R.string.health_smoothing),
        if (smoothingDays == 0) stringResource(R.string.health_smoothing_off)
            else stringResource(R.string.health_smoothing_days, smoothingDays), valueColor = c.primaryGreen)
    val sliderDescription = stringResource(R.string.health_smoothing)
    FineSlider(smoothingDays.toFloat(), 0f..30f, label = sliderDescription,
        onChange = { onSmoothingChange(it.roundToInt()) })
    if (selected != null) {
        Text("${formatChartDate(selected.ts)} · ${formatChartValue(selected.percent, "%")}", style = AppTextStyles.body, color = c.onSurface)
        Text(stringResource(R.string.health_point_details, selected.capacityMah, selected.designMah,
            "%.2f".format(selected.weight)), style = AppTextStyles.supporting, color = c.onSurfaceVar)
        smoothed.firstOrNull { it.ts == selected.ts }?.value?.let { fitted ->
            Text(stringResource(R.string.health_fitted_point, formatChartValue(fitted, "%")),
                style = AppTextStyles.supporting, color = c.onSurfaceVar)
        }
        if (selected.backfilled) Text(stringResource(R.string.health_backfilled), style = AppTextStyles.supporting, color = c.onSurfaceVar)
        FineAction(stringResource(R.string.health_open_session), { onOpenSession(selected.sessionId) })
    } else if (visible.isEmpty()) {
        Text(stringResource(R.string.health_need_sessions), style = AppTextStyles.supporting, color = c.onSurfaceVar)
    } else {
        Text(stringResource(if (selectedId == null) R.string.chart_touch_hint else R.string.chart_selection_unavailable),
            style = AppTextStyles.supporting, color = c.onSurfaceVar)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HealthLegend(fitEnabled: Boolean, measurementColor: Color, fitColor: Color) {
    val c = AppTheme.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.section), verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
            Canvas(Modifier.size(UiSize.sectionIcon)) { drawCircle(measurementColor, UiChartGeometry.point.toPx()) }
            Text(stringResource(R.string.health_legend_measurement), style = AppTextStyles.body, color = c.onSurface)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
            Canvas(Modifier.size(UiSize.sectionIcon)) {
                drawLine(fitColor, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), UiChartGeometry.line.toPx())
            }
            Text(stringResource(if (fitEnabled) R.string.health_legend_fit else R.string.health_legend_fit_off),
                style = AppTextStyles.body, color = c.onSurface)
        }
    }
}

private fun chartBounds(values: List<Float>, zero: Boolean, minSpan: Float = 1f): Pair<Float, Float> {
    val finite = values.filter { it.isFinite() }
    if (finite.isEmpty()) return 0f to (if (minSpan > 1) 100f else 1f)
    var min = finite.min()
    var max = finite.max()
    if (zero) { min = minOf(min, 0f); max = maxOf(max, 0f) }
    if (max - min < minSpan) {
        val center = (min + max) / 2
        min = center - minSpan / 2
        max = center + minSpan / 2
    }
    val pad = (max - min).coerceAtLeast(minSpan) * 0.12f
    return min - pad to max + pad
}

@Composable
private fun ChartCanvas(
    segments: List<List<TimePoint>>, dots: List<Pair<TimePoint, Float>>, raw: List<TimePoint>,
    startMs: Long, endMs: Long, bounds: Pair<Float, Float>, unit: String, lineColor: Color,
    selectedTs: Long?, onSelect: (Long?) -> Unit, dates: Boolean, description: String,
    dotColor: Color = lineColor,
) {
    val c = AppTheme.colors
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val textSize = with(density) { AppTextStyles.chartLabel.fontSize.toPx() }
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val valueLabels = (0..4).map { i ->
        val value = bounds.second - i * (bounds.second - bounds.first) / 4
        String.format(locale, if (unit == "°C" || unit == "%") "%.1f" else "%.0f", value)
    }
    val axisPaint = remember(c.onSurfaceVar, textSize) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.onSurfaceVar.toArgb(); this.textSize = textSize }
    }
    val left = maxOf(with(density) { UiChartGeometry.axisGutter.toPx() },
        valueLabels.maxOf { axisPaint.measureText(it) } + with(density) { UiSpacing.section.toPx() })
    val right = with(density) { UiSpacing.section.toPx() }
    val reportWidth = LocalChartWidthRequirement.current
    val requiredWidth = with(density) { (left + right).toDp() } +
        UiChartGeometry.plotMinWidth * density.fontScale.coerceAtLeast(1f) + UiSpacing.card * 2
    SideEffect { reportWidth(requiredWidth) }
    val textHeight = axisPaint.fontMetrics.descent - axisPaint.fontMetrics.ascent
    val top = maxOf(with(density) { UiChartGeometry.topInset.toPx() }, textHeight / 2 + with(density) { UiSpacing.inline.toPx() })
    val bottom = maxOf(with(density) { UiChartGeometry.bottomInset.toPx() }, textHeight + with(density) { UiSpacing.page.toPx() })
    val timeSpan = (endMs - startMs).coerceAtLeast(1L).toDouble()
    val valueSpan = (bounds.second - bounds.first).coerceAtLeast(0.01f)
    fun xy(point: TimePoint, width: Float, height: Float) = Offset(
        left + ((point.ts - startMs) / timeSpan).toFloat() * (width - left - right).coerceAtLeast(1f),
        top + (1f - ((point.value ?: bounds.first) - bounds.first) / valueSpan) * (height - top - bottom).coerceAtLeast(1f),
    )
    val formatter = remember(dates, endMs - startMs, locale) { SimpleDateFormat(
        if (dates) "MM-dd" else if (endMs - startMs <= 60_000) "HH:mm:ss" else "HH:mm", locale) }
    val selection = rememberUpdatedState(selectedTs)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val tapWidth = with(density) { UiChartGeometry.hitWidth.toPx() }
    val tapHeight = with(density) { UiChartGeometry.hitHeight.toPx() }
    val hitTest by rememberUpdatedState<(Offset) -> Long?> { tap ->
        val nearest = raw.asSequence().filter { it.value?.isFinite() == true }.minByOrNull {
            val p = xy(it, canvasSize.width.toFloat(), canvasSize.height.toFloat())
            (p.x - tap.x) * (p.x - tap.x) + (p.y - tap.y) * (p.y - tap.y)
        }
        val p = nearest?.let { xy(it, canvasSize.width.toFloat(), canvasSize.height.toFloat()) }
        if (p != null && abs(p.x - tap.x) <= tapWidth && abs(p.y - tap.y) <= tapHeight) nearest.ts else null
    }
    val timeLabels = (0..2).map { i -> formatter.format(Date(startMs + (endMs - startMs) * i / 2)) }
    val labelGap = with(density) { UiSpacing.item.toPx() }
    val endpointsFit = axisPaint.measureText(timeLabels.first()) + axisPaint.measureText(timeLabels.last()) + labelGap <= canvasSize.width - left - right
    val chartHeight = if (LocalPageColumns.current == 2) UiChartGeometry.expandedHeight else UiChartGeometry.height
    Spacer(Modifier.fillMaxWidth().height(chartHeight * density.fontScale.coerceAtLeast(1f))
        .background(c.surfaceHighest.copy(alpha = 0.25f), UiShapes.chart)
        .semantics { contentDescription = description }
        .onSizeChanged { canvasSize = it }
        .pointerInput(Unit) {
            detectTapGestures { tap -> latestOnSelect(hitTest(tap)) }
        }
        .drawWithCache {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.onSurfaceVar.toArgb(); this.textSize = textSize }
            val w = (size.width - left - right).coerceAtLeast(1f)
            val h = (size.height - top - bottom).coerceAtLeast(1f)
            val paths = segments.map { segment ->
                Path().apply {
                    segment.forEachIndexed { index, point ->
                        val p = xy(point, size.width, size.height)
                        if (index == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                    }
                }
            }
            val dotOffsets = dots.map { (point, alpha) -> xy(point, size.width, size.height) to alpha }
            val lineStroke = Stroke(UiChartGeometry.line.toPx(), cap = StrokeCap.Round)
            val selectionStroke = Stroke(UiChartGeometry.selectionLine.toPx())
            onDrawBehind {
                for (i in 0..4) {
                    val y = top + i * h / 4
                    drawLine(c.outlineVariant.copy(alpha = 0.25f), Offset(left, y), Offset(left + w, y), UiChartGeometry.gridLine.toPx())
                    paint.textAlign = Paint.Align.RIGHT
                    drawContext.canvas.nativeCanvas.drawText(valueLabels[i], left - UiSpacing.row.toPx(), y - (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2, paint)
                }
                if (bounds.first < 0 && bounds.second > 0 && !dates) {
                    val y = top + (1 - (0 - bounds.first) / valueSpan) * h
                    drawLine(c.outline.copy(alpha = 0.6f), Offset(left, y), Offset(left + w, y), UiChartGeometry.gridLine.toPx())
                }
                for (i in 0..2) {
                    if (!endpointsFit) continue
                    if (i == 1 && (paint.measureText(timeLabels[0]) + paint.measureText(timeLabels[1]) / 2 + labelGap > w / 2 ||
                        paint.measureText(timeLabels[2]) + paint.measureText(timeLabels[1]) / 2 + labelGap > w / 2)) continue
                    paint.textAlign = when (i) { 0 -> Paint.Align.LEFT; 2 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
                    drawContext.canvas.nativeCanvas.drawText(timeLabels[i], left + w * i / 2,
                        size.height - UiSpacing.item.toPx(), paint)
                }
                segments.forEachIndexed { index, segment ->
                    if (segment.size > 1) drawPath(paths[index], lineColor, style = lineStroke)
                    else segment.firstOrNull()?.let { drawCircle(lineColor, UiChartGeometry.singlePoint.toPx(), xy(it, size.width, size.height)) }
                }
                dotOffsets.forEach { (offset, alpha) ->
                    drawCircle(dotColor.copy(alpha = alpha), UiChartGeometry.point.toPx(), offset)
                    drawCircle(dotColor, UiChartGeometry.point.toPx(), offset, style = Stroke(UiChartGeometry.pointOutline.toPx()))
                }
                selection.value?.let { ts -> raw.firstOrNull { it.ts == ts && it.value?.isFinite() == true } }?.let {
                    drawCircle(c.onSurface, UiChartGeometry.selectionRadius.toPx(), xy(it, size.width, size.height), style = selectionStroke)
                }
            }
    })
    if (canvasSize.width > 0 && !endpointsFit) {
        Text("${timeLabels.first()} → ${timeLabels.last()}", style = AppTextStyles.supporting, color = c.onSurfaceVar)
    }
}

fun formatChartDate(ts: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))
private fun formatChartValue(value: Float, unit: String): String =
    (if (unit == "mA") "%+.0f".format(value) else "%.1f".format(value)) + " " + unit
