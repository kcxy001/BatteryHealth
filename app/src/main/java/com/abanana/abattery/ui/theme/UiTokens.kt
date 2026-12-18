package com.abanana.abattery.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object UiSpacing {
    val inline = 4.dp
    val row = 6.dp
    val item = 8.dp
    val section = 12.dp
    val page = 16.dp
    val card = 20.dp
    val cardPadding = PaddingValues(card)
}

object UiSize {
    val appIcon = 36.dp
    const val appIconBitmapPixels = 128
    val touchTarget = 48.dp
    val toolbar = 56.dp
    val icon = 22.dp
    val sectionIcon = 18.dp
    val divider = 0.5.dp
    val progress = 4.dp
    val heroProgress = 8.dp
    val sliderTrack = 3.dp
    val sliderThumb = 6.dp
}

object UiLayout {
    const val fixedBarZIndex = 1f
    const val fixedBarTraversalIndex = -1f
    val singlePaneMaxWidth = 720.dp
    val contentMaxWidth = singlePaneMaxWidth
    val multiPaneMaxWidth = 1200.dp
    val expandedWidthBoundary = 840.dp
    val compactHeightBoundary = 480.dp
    val cardMinWidth = 360.dp
    val historyListMinWidth = 320.dp
    val historyListPreferredWidth = 360.dp
    val historyDetailMinWidth = 480.dp
    val dialogMaxWidth = 560.dp
    const val dialogMaxHeightFraction = 0.9f
    val pairMinWidth = 300.dp
    val statCellMinWidth = 100.dp
    val historySummaryCellMinWidth = 72.dp
    val appIdentityWithTrailingMinWidth = 200.dp
    val dialogListMaxHeight = 420.dp
    const val dialogListHeightFraction = 0.4f
}

object UiShapes {
    val card = RoundedCornerShape(16.dp)
    val chart = RoundedCornerShape(12.dp)
    val material = Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = chart,
        large = card,
        extraLarge = RoundedCornerShape(24.dp),
    )
}

object UiChartGeometry {
    val historyBarWidth = 10.dp
    const val historyBarGapRatio = 1.3f
    val historyHeight = 172.dp
    val historyPlotTop = 12.dp
    val historyPlotBottom = 144.dp
    val historyEdge = 8.dp
    val historyRadius = 3.dp
    val historyHighlightInset = 0.75.dp
    val detailCurveHeight = 84.dp
    val detailCurveInset = 10.dp
    val height = 190.dp
    val expandedHeight = 240.dp
    val plotMinWidth = 240.dp
    val axisGutter = 48.dp
    val topInset = 14.dp
    val bottomInset = 30.dp
    val hitWidth = 32.dp
    val hitHeight = 40.dp
    val line = 2.dp
    val gridLine = 1.dp
    val selectionLine = 1.5.dp
    val singlePoint = 2.5.dp
    val point = 4.dp
    val pointOutline = 1.dp
    val selectionRadius = 7.dp
}
