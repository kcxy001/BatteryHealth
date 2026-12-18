package com.abanana.abattery.presentation.components

import org.junit.Assert.*
import org.junit.Test

class AdaptiveGeometryTest {
    @Test fun windowBoundariesUseActualCapacity() {
        assertEquals(1, pageColumns(839f, 900f, 839f, 1f))
        assertEquals(2, pageColumns(840f, 480f, 840f, 1f))
        assertEquals(1, pageColumns(1024f, 479f, 1024f, 1f))
        assertEquals(1, pageColumns(840f, 900f, 750f, 1f))
        assertEquals(2, pageColumns(840f, 900f, 768f, 1f))
    }

    @Test fun fontScaleReducesColumnsWithoutChangingSingleCardMinimum() {
        assertEquals(1, pageColumns(960f, 900f, 960f, 1.3f))
        assertEquals(2, pageColumns(1024f, 768f, 1024f, 1.3f))
        assertEquals(1, pageColumns(840f, 900f, 840f, 2f))
        assertEquals(1, pageColumns(1600f, 900f, 1600f, 2f))
        assertEquals(2, pageColumns(1600f, 900f, 1600f, .8f))
        assertEquals(1, pageColumns(320f, 900f, 320f, 2f))
    }

    private fun pack(heights: List<Int>, spans: List<Boolean> = heights.map { false }, columns: Int = 2) =
        packCards(heights.indices.map { "card-$it" }, heights, spans, 1000, columns, 16, 12)

    @Test fun unequalCardsFollowShorterColumnWithoutRowGaps() {
        val cards = pack(listOf(100, 400, 200, 80, 150, 300))
        assertEquals(listOf(0, 0, 112, 324, 412, 416), cards.map { it.y })
        assertEquals(listOf(0, 508, 0, 0, 508, 0), cards.map { it.x })
        cards.groupBy { it.x }.values.forEach { column ->
            column.zipWithNext().forEach { (before, after) -> assertEquals(before.y + before.height + 12, after.y) }
        }
    }

    @Test fun fullWidthNoticeFormsOneBarrierThenPackingContinues() {
        val cards = pack(listOf(100, 300, 80, 100, 100), listOf(false, false, true, false, false))
        assertEquals(1000, cards[2].width)
        assertEquals(312, cards[2].y)
        assertEquals(404, cards[3].y)
        assertEquals(404, cards[4].y)
    }

    @Test fun singleColumnRetainsSourceOrderAndAllContent() {
        val cards = pack(listOf(100, 400, 200), columns = 1)
        assertEquals(listOf(0, 112, 524), cards.map { it.y })
        assertTrue(cards.all { it.x == 0 && it.width == 1000 })
    }

    @Test fun anchorRestoresSameCardAfterReflowAndClampsShrinkingContent() {
        val narrow = pack(listOf(100, 400, 200), columns = 1)
        val wide = pack(listOf(100, 400, 200))
        val anchor = visibleCard(narrow, 550)!!
        assertEquals("card-2", anchor.key)
        assertEquals(138, restoredCardOffset(wide, anchor.key, 550 - anchor.y))
        assertEquals(311, restoredCardOffset(wide, anchor.key, 500))
        assertNull(restoredCardOffset(wide, "removed", 0))
    }

    @Test fun visibleAnchorChoosesLatestOverlappingCardInMasonry() {
        val cards = pack(listOf(100, 400, 200))
        assertEquals("card-2", visibleCard(cards, 130)?.key)
        assertEquals("card-1", visibleCard(cards, 330)?.key)
    }
}
