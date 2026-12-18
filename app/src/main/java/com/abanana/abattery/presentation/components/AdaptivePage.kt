package com.abanana.abattery.presentation.components

import android.app.Activity
import android.os.Build
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import com.abanana.abattery.ui.theme.UiLayout
import com.abanana.abattery.ui.theme.UiSpacing

internal val LocalAppWindow = staticCompositionLocalOf { DpSize.Unspecified }
internal val LocalPageColumns = staticCompositionLocalOf { 1 }
internal val LocalChartWidthRequirement = staticCompositionLocalOf<(Dp) -> Unit> { {} }

@Composable
fun AdaptiveWindowProvider(content: @Composable () -> Unit) {
    val activity = LocalContext.current as Activity
    val view = LocalView.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    var pixels by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    DisposableEffect(activity, view, configuration) {
        fun update() {
            val bounds = if (Build.VERSION.SDK_INT >= 30) activity.windowManager.currentWindowMetrics.bounds else null
            pixels = androidx.compose.ui.unit.IntSize(bounds?.width() ?: view.rootView.width,
                bounds?.height() ?: view.rootView.height)
        }
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        view.addOnLayoutChangeListener(listener)
        update()
        onDispose { view.removeOnLayoutChangeListener(listener) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Before API 30 decor bounds can resize with the IME; retain the last full height.
        val ime = WindowInsets.ime.getBottom(density)
        var fullHeight by remember(configuration.orientation, maxWidth) { mutableStateOf(maxHeight) }
        if (ime == 0) SideEffect { fullHeight = maxHeight }
        val window = if (Build.VERSION.SDK_INT >= 30 && pixels.width > 0)
            with(density) { DpSize(pixels.width.toDp(), pixels.height.toDp()) }
        else DpSize(maxWidth, if (ime > 0) fullHeight else maxHeight)
        CompositionLocalProvider(LocalAppWindow provides window, content = content)
    }
}

@Composable
internal fun adaptiveColumns(availableWidth: Dp? = null): Int {
    val window = LocalAppWindow.current
    if (window == DpSize.Unspecified) return 1
    val density = LocalDensity.current
    val safe = WindowInsets.safeDrawing
    val safeWidth = window.width - with(density) { (safe.getLeft(this, androidx.compose.ui.unit.LayoutDirection.Ltr) +
        safe.getRight(this, androidx.compose.ui.unit.LayoutDirection.Ltr)).toDp() }
    return pageColumns(window.width.value, window.height.value,
        minOf(safeWidth.value, availableWidth?.value ?: safeWidth.value), density.fontScale)
}

/** Full-width bar background, centered content matching the pilot page width. */
fun Modifier.adaptiveContentWidth(columns: Int): Modifier = widthIn(max =
    if (columns == 2) UiLayout.multiPaneMaxWidth else UiLayout.singlePaneMaxWidth).fillMaxWidth()

class AdaptivePageScope internal constructor() {
    internal val items = mutableListOf<PageItem>()
    fun item(key: String, fullSpan: Boolean = false, content: @Composable () -> Unit) {
        items += PageItem(key, fullSpan, content)
    }
}

internal data class PageItem(val key: String, val fullSpan: Boolean, val content: @Composable () -> Unit)

private class PageAnchor {
    var key: String? = null
    var offset = 0
    var signature: String? = null
    var cards by mutableStateOf(emptyList<CardPlacement>())
    var restore by mutableStateOf<Int?>(null)

    fun record(scroll: Int) {
        if (restore != null) return
        visibleCard(cards, scroll)?.let { key = it.key; offset = (scroll - it.y).coerceAtLeast(0) }
    }

    fun placed(next: List<CardPlacement>, nextSignature: String) {
        if (signature != nextSignature) restore = restoredCardOffset(next, key, offset)
        signature = nextSignature
        cards = next
    }

    companion object {
        val saver = Saver<PageAnchor, List<Any>>(
            save = { listOf(it.key.orEmpty(), it.offset) },
            restore = { values -> PageAnchor().apply { key = (values[0] as String).ifEmpty { null }; offset = values[1] as Int } })
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AdaptivePage(modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState(), maxColumns: Int = 2,
    content: AdaptivePageScope.() -> Unit) {
    val anchor = rememberSaveable(saver = PageAnchor.saver) { PageAnchor() }
    val items = AdaptivePageScope().apply(content).items
    require(items.map { it.key }.distinct().size == items.size)
    val chartWidths = remember { mutableStateMapOf<String, Dp>() }
    val density = LocalDensity.current
    LaunchedEffect(anchor, scrollState) {
        snapshotFlow { scrollState.value to anchor.cards }.collect { (scroll, _) -> anchor.record(scroll) }
    }
    LaunchedEffect(anchor.restore) {
        anchor.restore?.let { target ->
            scrollState.scrollTo(target)
            anchor.restore = null
            anchor.record(scrollState.value)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        contentAlignment = Alignment.TopCenter) {
        val columns = minOf(maxColumns, adaptiveColumns(maxWidth))
        CompositionLocalProvider(LocalPageColumns provides columns) {
            Layout(modifier = Modifier.adaptiveContentWidth(columns).fillMaxHeight()
                .verticalScroll(scrollState).padding(horizontal = UiSpacing.page, vertical = UiSpacing.item)
                .semantics { isTraversalGroup = true; testTagsAsResourceId = true }, content = {
                items.forEachIndexed { index, item -> key(item.key) {
                    CompositionLocalProvider(LocalChartWidthRequirement provides { required -> chartWidths[item.key] = required }) {
                        Box(Modifier.testTag("adaptive-card-${item.key}")
                            .semantics { isTraversalGroup = true; traversalIndex = index.toFloat() }) { item.content() }
                    }
                } }
            }) { measurables, constraints ->
                val gapX = UiSpacing.page.roundToPx()
                val gapY = UiSpacing.section.roundToPx()
                val width = constraints.maxWidth
                val cardWidth = (width - gapX * (columns - 1)) / columns
                val spans = items.map { it.fullSpan || (chartWidths[it.key]?.roundToPx() ?: 0) > cardWidth }
                val measured = measurables.mapIndexed { i, measurable ->
                    measurable.measure(Constraints.fixedWidth(if (columns == 1 || spans[i]) width else cardWidth))
                }
                val cards = packCards(items.map { it.key }, measured.map { it.height }, spans, width, columns, gapX, gapY)
                // Scroll keeps the viewport's minimum height. Respect it to avoid the
                // automatic centering of a short layout inside that coerced size.
                val height = maxOf(constraints.minHeight,
                    (cards.maxOfOrNull { it.y + it.height } ?: 0) + UiSpacing.page.roundToPx())
                layout(width, height) {
                    anchor.placed(cards.map { it.copy(y = it.y + UiSpacing.item.roundToPx()) }, "$width:$columns:${density.fontScale}")
                    cards.forEachIndexed { i, position -> measured[i].placeRelative(position.x, position.y) }
                }
            }
        }
    }
}
