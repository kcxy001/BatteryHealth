package com.abanana.abattery.presentation.history

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.abanana.abattery.R
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.presentation.components.SectionCard
import com.abanana.abattery.ui.theme.*
import com.abanana.abattery.presentation.components.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.distinctUntilChanged

// Equal-width categories preserve the session order independently of duration.
private val SessionBarWidth = UiChartGeometry.historyBarWidth
private const val SessionBarGapRatio = UiChartGeometry.historyBarGapRatio

@Composable
private fun historyChartHeight() = UiChartGeometry.historyHeight * LocalDensity.current.fontScale.coerceAtLeast(1f)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SessionBatteryChart(sessions: List<SessionEntity>, isCharge: Boolean,
    selectedId: Long?, savedOffset: Int, onSelect: (Long) -> Unit,
    onOffset: (Int) -> Unit, onLocate: (Long) -> Unit, onDetail: (Long) -> Unit) {
    val c = AppTheme.colors
    val density = LocalDensity.current
    val accent = if (isCharge) c.primaryGreen else c.secondary
    val ordered = remember(sessions) { sessions.sortedWith(compareBy<SessionEntity> { it.startTs }.thenBy { it.id }) }
    val selected = if (selectedId == null) ordered.lastOrNull() else ordered.firstOrNull { it.id == selectedId }
    val scrollState = rememberScrollState(savedOffset)
    var positioned by rememberSaveable(isCharge) { mutableStateOf(false) }
    LaunchedEffect(ordered.isNotEmpty()) {
        if (ordered.isNotEmpty() && !positioned && savedOffset == 0 && selectedId == null) {
            withFrameNanos { }
            scrollState.scrollTo(scrollState.maxValue)
            positioned = true
        }
    }
    LaunchedEffect(scrollState) {
        androidx.compose.runtime.snapshotFlow { scrollState.isScrollInProgress }
            .distinctUntilChanged().collect { moving -> if (!moving) onOffset(scrollState.value) }
    }
    androidx.compose.runtime.DisposableEffect(scrollState) {
        onDispose { onOffset(scrollState.value) }
    }
    val locale = Locale.getDefault()
    val dateFormat = remember(locale) { SimpleDateFormat("MM-dd", locale) }
    val timeFormat = remember(locale) { SimpleDateFormat("HH:mm", locale) }
    val timestampFormat = remember(locale) { SimpleDateFormat("yyyy-MM-dd HH:mm", locale) }
    val dates = remember(ordered, locale) { ordered.map { dateFormat.format(Date(it.startTs)) } }
    val times = remember(ordered, locale) { ordered.map { timeFormat.format(Date(it.startTs)) } }
    val na = stringResource(R.string.value_na)
    val descriptions = remember(ordered, locale, na) { ordered.joinToString("; ") {
        "${timestampFormat.format(Date(it.startTs))}: ${it.validStartSoc()?.let { soc -> "$soc%" } ?: na} → " +
            (it.validEndSoc()?.let { soc -> "$soc%" } ?: na)
    }
    }
    val chartDescription = stringResource(R.string.history_battery_chart_accessibility, ordered.size, descriptions)

    SectionCard(contentPadding = PaddingValues(UiSpacing.page)) {
        SectionHeader(label = {
            Text(stringResource(R.string.session_soc_change), style = AppTextStyles.value, color = c.onSurface)
        }, action = {
            Text(stringResource(R.string.history_battery_chart_range), style = AppTextStyles.supporting, color = c.onSurfaceVar)
        })
        Spacer(Modifier.height(UiSpacing.inline))
        Row(Modifier.fillMaxWidth().semantics { contentDescription = chartDescription }) {
            BatteryPercentageAxis()
            BoxWithConstraints(Modifier.weight(1f)) {
                val pitch = SessionBarWidth * (1f + SessionBarGapRatio)
                val recordsWidth = UiChartGeometry.historyEdge * 2 + SessionBarWidth + pitch * (ordered.size - 1).coerceAtLeast(0)
                val plotWidth = maxOf(maxWidth, recordsWidth)
                val viewportWidth = with(LocalDensity.current) { maxWidth.toPx() }
                LaunchedEffect(selectedId, ordered, maxWidth) {
                    val index = ordered.indexOfFirst { it.id == selectedId }
                    if (index >= 0) scrollState.scrollTo((index * with(density) { pitch.toPx() } - viewportWidth / 2).toInt().coerceAtLeast(0))
                }
                Box(Modifier.fillMaxWidth().horizontalScroll(scrollState)) {
                    SessionRangePlot(
                        ordered, dates, times, selected?.id, isCharge,
                        scrollState.value, viewportWidth,
                        Modifier.width(plotWidth).height(historyChartHeight()),
                        onSelect = onSelect,
                    )
                }
                if (ordered.isEmpty()) {
                    Text(
                        stringResource(R.string.history_battery_chart_empty),
                        style = AppTextStyles.body,
                        color = c.onSurfaceVar,
                        modifier = Modifier.align(Alignment.Center).padding(bottom = UiChartGeometry.bottomInset),
                    )
                }
            }
        }
        if (selectedId != null && selected == null) {
            Text(stringResource(R.string.chart_selection_unavailable), style = AppTextStyles.body, color = c.onSurfaceVar)
        }
        if (selected != null) {
            val start = selected.validStartSoc()
            val end = selected.validEndSoc()
            val delta = if (start != null && end != null) end - start else null
            val deltaText = delta?.let { (if (it > 0) "+" else if (it < 0) "−" else "") + abs(it) + "%" } ?: na
            Text(
                stringResource(
                    R.string.history_battery_chart_selected,
                    timestampFormat.format(Date(selected.startTs)),
                    start?.let { "$it%" } ?: na,
                    end?.let { "$it%" } ?: na,
                    deltaText,
                ),
                style = AppTextStyles.body,
                color = accent,
            )
            Text(selected.endTs?.let { timestampFormat.format(Date(it)) } ?: na,
                style = AppTextStyles.supporting, color = c.onSurfaceVar)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                com.abanana.abattery.presentation.components.FineAction(stringResource(R.string.history_locate), { onLocate(selected.id) })
                com.abanana.abattery.presentation.components.FineAction(stringResource(R.string.history_details), { onDetail(selected.id) })
            }
        }
    }
}

@Composable
private fun BatteryPercentageAxis() {
    val c = AppTheme.colors
    val density = LocalDensity.current
    val paint = remember(c.onSurfaceVar, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c.onSurfaceVar.toArgb()
            textSize = with(density) { AppTextStyles.chartLabel.fontSize.toPx() }
            textAlign = Paint.Align.RIGHT
        }
    }
    // Allow the 100% label to fit even when the system font is enlarged.
    val axisWidth = with(density) { (paint.measureText("100%") + UiSpacing.item.toPx()).toDp() }
    Canvas(Modifier.width(axisWidth).height(historyChartHeight())) {
        val top = (UiChartGeometry.historyPlotTop * density.fontScale.coerceAtLeast(1f)).toPx()
        val bottom = (UiChartGeometry.historyPlotBottom * density.fontScale.coerceAtLeast(1f)).toPx()
        for (soc in 0..100 step 20) {
            val y = bottom - soc / 100f * (bottom - top)
            drawContext.canvas.nativeCanvas.drawText(
                "$soc%", size.width - UiSpacing.row.toPx(), y - (paint.ascent() + paint.descent()) / 2, paint,
            )
        }
    }
}

@Composable
private fun SessionRangePlot(
    sessions: List<SessionEntity>,
    dates: List<String>,
    times: List<String>,
    selectedId: Long?,
    isCharge: Boolean,
    scrollOffset: Int,
    viewportWidth: Float,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
) {
    val c = AppTheme.colors
    val accent = if (isCharge) c.primaryGreen else c.secondary
    val density = LocalDensity.current
    val barWidth = with(density) { SessionBarWidth.toPx() }
    val gap = barWidth * SessionBarGapRatio
    val pitch = barWidth + gap
    val edge = with(density) { UiChartGeometry.historyEdge.toPx() }
    val paint = remember(c.onSurfaceVar, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c.onSurfaceVar.toArgb()
            textSize = with(density) { AppTextStyles.chartLabel.fontSize.toPx() }
            textAlign = Paint.Align.CENTER
        }
    }
    val labelWidth = (dates + times).maxOfOrNull { paint.measureText(it) } ?: 0f
    val labelStride = ceil((labelWidth + with(density) { UiSpacing.inline.toPx() }) / pitch).toInt().coerceAtLeast(1)
    Canvas(
        modifier.pointerInput(sessions, barWidth, edge, density.fontScale) {
            detectTapGestures { point ->
                // Use content coordinates; horizontalScroll already translates pointer positions.
                val index = floor((point.x - edge + gap / 2) / pitch).toInt()
                if (index in sessions.indices && point.y <= with(density) { (UiChartGeometry.historyPlotBottom * density.fontScale.coerceAtLeast(1f)).toPx() }) {
                    onSelect(sessions[index].id)
                }
            }
        },
    ) {
        val top = (UiChartGeometry.historyPlotTop * density.fontScale.coerceAtLeast(1f)).toPx()
        val bottom = (UiChartGeometry.historyPlotBottom * density.fontScale.coerceAtLeast(1f)).toPx()
        fun y(soc: Int) = bottom - soc / 100f * (bottom - top)
        for (soc in 0..100 step 20) {
            drawLine(
                c.outlineVariant.copy(alpha = if (soc == 0) 0.45f else 0.22f),
                Offset(0f, y(soc)), Offset(size.width, y(soc)), strokeWidth = UiChartGeometry.gridLine.toPx(),
            )
        }
        val firstVisible = floor((scrollOffset - edge) / pitch).toInt().coerceAtLeast(0)
        val lastVisible = ceil((scrollOffset + viewportWidth - edge) / pitch).toInt().coerceAtMost(sessions.lastIndex)
        var lastLabelX = -10000f
        for (index in firstVisible..lastVisible) {
            val session = sessions[index]
            val x = edge + index * pitch
            val start = session.validStartSoc()
            val end = session.validEndSoc()
            val selected = session.id == selectedId
            if (start != null && end != null) {
                val barTop = y(max(start, end))
                val barBottom = y(min(start, end))
                if (start == end) {
                    drawLine(accent, Offset(x, barTop), Offset(x + barWidth, barTop), strokeWidth = UiChartGeometry.gridLine.toPx())
                } else {
                    val height = barBottom - barTop
                    val radius = min(UiChartGeometry.historyRadius.toPx(), height / 2)
                    drawRoundRect(
                        accent.copy(alpha = if (selected) 1f else 0.65f),
                        topLeft = Offset(x, barTop), size = Size(barWidth, height),
                        cornerRadius = CornerRadius(radius),
                    )
                    if (selected && height >= UiChartGeometry.historyRadius.toPx()) {
                        val inset = UiChartGeometry.historyHighlightInset.toPx()
                        drawRoundRect(
                            c.onSurface.copy(alpha = 0.45f),
                            topLeft = Offset(x + inset, barTop + inset),
                            size = Size(barWidth - inset * 2, (height - inset * 2).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
                            style = Stroke(inset * 2),
                        )
                    }
                }
            } else {
                // Preserve this session's slot without inventing a battery level.
                drawContext.canvas.nativeCanvas.drawText("—", x + barWidth / 2, (top + bottom) / 2, paint)
            }
            val centerX = x + barWidth / 2
            val dayBoundary = index == 0 || dates[index] != dates[index - 1]
            if (dayBoundary) {
                drawLine(c.outlineVariant.copy(alpha = .22f), Offset(x - gap / 2, top), Offset(x - gap / 2, bottom), UiSize.divider.toPx())
                val labelHalfWidth = paint.measureText(dates[index]) / 2
                if (centerX - lastLabelX > labelHalfWidth * 2 + UiSize.appIcon.toPx() &&
                    centerX - labelHalfWidth >= scrollOffset && centerX + labelHalfWidth <= scrollOffset + viewportWidth) {
                    drawContext.canvas.nativeCanvas.drawText(dates[index], centerX, (UiChartGeometry.historyPlotBottom * density.fontScale.coerceAtLeast(1f)).toPx() + with(density) { AppTextStyles.chartLabel.lineHeight.toPx() } - paint.ascent(), paint)
                    lastLabelX = centerX
                }
            }
        }
    }
}

private fun SessionEntity.validStartSoc() = startSoc?.takeIf { it in 0..100 }
private fun SessionEntity.validEndSoc() = endSoc?.takeIf { it in 0..100 }
