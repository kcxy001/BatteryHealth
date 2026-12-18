package com.abanana.abattery.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import com.abanana.abattery.ui.theme.*

internal data class HistoryPanes(val list: Float, val detail: Float)

internal fun historyPanes(width: Float, height: Float, availableWidth: Float, fontScale: Float): HistoryPanes? {
    val f = fontScale.coerceAtLeast(1f)
    val inner = minOf(availableWidth, UiLayout.multiPaneMaxWidth.value) - UiSpacing.page.value * 2
    val gap = UiSpacing.page.value
    if (width < UiLayout.expandedWidthBoundary.value || height < UiLayout.compactHeightBoundary.value ||
        inner < (UiLayout.historyListMinWidth.value + UiLayout.historyDetailMinWidth.value) * f + gap) return null
    val list = minOf(UiLayout.historyListPreferredWidth.value * f, inner - gap - UiLayout.historyDetailMinWidth.value * f)
    return HistoryPanes(list, inner - gap - list)
}

@Composable
internal fun currentHistoryPanes(availableWidth: Dp? = null): HistoryPanes? {
    val window = LocalAppWindow.current
    if (window == DpSize.Unspecified) return null
    val density = LocalDensity.current
    val insets = WindowInsets.safeDrawing
    val safeWidth = window.width - with(density) {
        (insets.getLeft(this, androidx.compose.ui.unit.LayoutDirection.Ltr) + insets.getRight(this, androidx.compose.ui.unit.LayoutDirection.Ltr)).toDp()
    }
    return historyPanes(window.width.value, window.height.value,
        minOf(safeWidth.value, availableWidth?.value ?: safeWidth.value), density.fontScale)
}

/** Keep both pane trees alive while only placing the current compact destination. */
@Composable
internal fun AdaptiveListDetail(hasDetail: Boolean, modifier: Modifier = Modifier,
    list: @Composable () -> Unit, detail: @Composable () -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        contentAlignment = Alignment.TopCenter) {
        val panes = currentHistoryPanes(maxWidth)
        val max = if (panes != null) UiLayout.multiPaneMaxWidth else UiLayout.singlePaneMaxWidth
        Layout(content = {
            Box(Modifier.fillMaxSize()) { list() }
            Box(Modifier.fillMaxSize()) { detail() }
        }, modifier = Modifier.widthIn(max = max).fillMaxSize()
            .padding(horizontal = if (panes != null) UiSpacing.page else Dp.Hairline)) { measurables, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val listWidth = panes?.list?.let { Dp(it).roundToPx() } ?: width
            val gap = if (panes != null) UiSpacing.page.roundToPx() else 0
            val detailWidth = if (panes != null) width - listWidth - gap else width
            val l = measurables[0].measure(Constraints.fixed(listWidth, height))
            val d = measurables[1].measure(Constraints.fixed(detailWidth, height))
            layout(width, height) {
                if (panes != null || !hasDetail) l.placeRelative(0, 0)
                if (panes != null || hasDetail) d.placeRelative(if (panes != null) listWidth + gap else 0, 0)
            }
        }
    }
}
