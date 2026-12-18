package com.abanana.abattery.presentation.components

import com.abanana.abattery.ui.theme.UiLayout
import com.abanana.abattery.ui.theme.UiSpacing

internal fun pageColumns(windowWidth: Float, windowHeight: Float, safeWidth: Float, fontScale: Float): Int {
    val columnWidth = (minOf(safeWidth, UiLayout.multiPaneMaxWidth.value) -
        UiSpacing.page.value * 3) / 2
    return if (windowWidth >= UiLayout.expandedWidthBoundary.value &&
        windowHeight >= UiLayout.compactHeightBoundary.value &&
        columnWidth >= UiLayout.cardMinWidth.value * fontScale.coerceAtLeast(1f)) 2 else 1
}

internal data class CardPlacement(val key: String, val x: Int, val y: Int, val width: Int, val height: Int)

/** Source order stays stable; each normal card follows the shorter column without row gaps. */
internal fun packCards(keys: List<String>, heights: List<Int>, fullSpan: List<Boolean>,
    width: Int, columns: Int, horizontalGap: Int, verticalGap: Int): List<CardPlacement> {
    require(columns in 1..2 && keys.size == heights.size && keys.size == fullSpan.size)
    val bottoms = IntArray(columns)
    val columnWidth = (width - horizontalGap * (columns - 1)) / columns
    return keys.mapIndexed { index, key ->
        val spans = columns == 1 || fullSpan[index]
        val column = if (spans) 0 else bottoms.indices.minBy { bottoms[it] }
        val y = if (spans) bottoms.max() else bottoms[column]
        val result = CardPlacement(key, column * (columnWidth + horizontalGap), y,
            if (spans) width else columnWidth, heights[index])
        if (spans) bottoms.fill(y + heights[index] + verticalGap)
        else bottoms[column] = y + heights[index] + verticalGap
        result
    }
}

internal fun visibleCard(cards: List<CardPlacement>, scroll: Int): CardPlacement? =
    cards.filter { it.y <= scroll && it.y + it.height > scroll }.maxByOrNull { it.y }
        ?: cards.firstOrNull { it.y >= scroll } ?: cards.lastOrNull()

internal fun restoredCardOffset(cards: List<CardPlacement>, key: String?, offset: Int): Int? =
    cards.firstOrNull { it.key == key }?.let { it.y + offset.coerceIn(0, (it.height - 1).coerceAtLeast(0)) }
