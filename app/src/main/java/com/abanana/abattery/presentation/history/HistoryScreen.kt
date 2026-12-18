package com.abanana.abattery.presentation.history

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.TabRowDefaults
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abanana.abattery.R
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.monitor.BatteryMonitorRepository.SessionDetail
import com.abanana.abattery.presentation.battery.BatteryViewModel
import com.abanana.abattery.presentation.battery.BatteryLifecycleEffect
import com.abanana.abattery.presentation.components.SectionCard
import com.abanana.abattery.ui.theme.*
import com.abanana.abattery.presentation.components.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    profileId: String? = null,
    viewModel: BatteryViewModel = hiltViewModel(LocalContext.current as ComponentActivity),
    historyModel: HistoryViewModel = hiltViewModel(),
) {
    val c = AppTheme.colors
    BatteryLifecycleEffect(viewModel)
    val windows by historyModel.windows.collectAsStateWithLifecycle()
    val now = androidx.compose.runtime.remember { System.currentTimeMillis() }
    val chargeItems = historyModel.paging(0).collectAsLazyPagingItems()
    val dischargeItems = historyModel.paging(1).collectAsLazyPagingItems()
    var selectedTab by rememberSaveable { mutableStateOf(historyModel.selectedTab) }
    var chargeDetail by rememberSaveable(profileId) { mutableStateOf<Long?>(null) }
    var dischargeDetail by rememberSaveable(profileId) { mutableStateOf<Long?>(null) }
    val opened = if (selectedTab == 0) chargeDetail else dischargeDetail
    val split = currentHistoryPanes() != null
    val closeDetail = { if (selectedTab == 0) chargeDetail = null else dischargeDetail = null }
    val openDetail: (Long) -> Unit = { id ->
        historyModel.select(selectedTab, id)
        if (selectedTab == 0) chargeDetail = id else dischargeDetail = id
    }
    androidx.activity.compose.BackHandler(enabled = opened != null) { closeDetail() }
    val isCharge = selectedTab == 0
    val type = selectedTab
    val state = windows.getValue(selectedTab)
    val sessions = state.rows
    val paged = if (isCharge) chargeItems else dischargeItems
    val chargeListState = rememberLazyListState()
    val dischargeListState = rememberLazyListState()
    val listState = if (isCharge) chargeListState else dischargeListState
    val accent = if (isCharge) c.primaryGreen else c.secondary
    var draggedDay by androidx.compose.runtime.remember(selectedTab) { mutableStateOf<java.time.LocalDate?>(null) }
    androidx.compose.runtime.LaunchedEffect(profileId) { historyModel.range(profileId) }
    fun saveViewport() {
        val row = paged.itemSnapshotList.items.getOrNull(listState.firstVisibleItemIndex - 1)
        historyModel.visible(type, row?.id, listState.firstVisibleItemScrollOffset,
            row?.startTs?.let(HistoryViewModel::localDay))
    }
    androidx.compose.runtime.LaunchedEffect(selectedTab, state.scrollRevision, paged) {
        val target = state.targetId ?: return@LaunchedEffect
        val rows = androidx.compose.runtime.snapshotFlow { paged.itemSnapshotList.items }
            .filter { list -> list.any { it.id == target } }.first()
        listState.scrollToItem(rows.indexOfFirst { it.id == target } + 1, state.anchorOffset)
        historyModel.visible(type, target, state.anchorOffset, rows.first { it.id == target }.startTs.let(HistoryViewModel::localDay))
        historyModel.positioned(type, state.scrollRevision)
    }
    androidx.compose.runtime.LaunchedEffect(selectedTab, listState, paged) {
        androidx.compose.runtime.snapshotFlow { listState.isScrollInProgress }.distinctUntilChanged()
            .collect { moving -> if (!moving) saveViewport() }
    }
    androidx.compose.runtime.DisposableEffect(selectedTab, listState, paged) {
        onDispose { saveViewport() }
    }
    androidx.compose.runtime.LaunchedEffect(selectedTab, paged) {
        androidx.compose.runtime.snapshotFlow { paged.itemSnapshotList.items }.distinctUntilChanged()
            .collect { historyModel.loaded(type, it) }
    }
    Column(Modifier.fillMaxSize().background(c.background).semantics { testTagsAsResourceId = true }) {
        FeatureTopBar(stringResource(if (!split && opened != null) R.string.session_detail_title else R.string.history_title),
            if (!split && opened != null) closeDetail else onBack, adaptive = true, contentColumns = if (split) 2 else 1)
        AdaptiveListDetail(opened != null, Modifier.weight(1f), list = {
        Column(Modifier.fillMaxSize()) {
        TabRow(selectedTab, containerColor = c.background, contentColor = accent,
            indicator = { positions -> TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(positions[selectedTab]), color = accent) },
            divider = {}, modifier = Modifier.padding(horizontal = UiSpacing.page)) {
            listOf(R.string.history_charge_tab, R.string.history_discharge_tab).forEachIndexed { index, label ->
                Tab(selectedTab == index, modifier = Modifier.heightIn(min = UiSize.touchTarget), onClick = {
                    historyModel.selectedTab = index
                    selectedTab = index
                }, selectedContentColor = accent, unselectedContentColor = c.onSurfaceVar,
                    text = { Text(stringResource(label), style = AppTextStyles.value) })
            }
        }
        val earliest = state.bounds.earliestMs?.let(HistoryViewModel::localDay)
        val latest = state.bounds.latestMs?.let(HistoryViewModel::localDay)
        val actual = draggedDay ?: state.actualDate ?: latest
        Row(Modifier.fillMaxWidth().padding(horizontal = UiSpacing.page), verticalAlignment = Alignment.CenterVertically) {
            Text(actual?.toString() ?: "", color = c.onSurface, style = AppTextStyles.body, modifier = Modifier.weight(1f))
            if (state.locating) Text(stringResource(R.string.history_locating), color = c.onSurfaceVar, style = AppTextStyles.supporting)
        }
        if (state.error) FineAction(stringResource(R.string.history_retry), {
            historyModel.refresh(selectedTab); paged.retry()
        })
        if (state.removed) Text(stringResource(R.string.history_record_removed), color = c.secondary,
            style = AppTextStyles.supporting, modifier = Modifier.padding(horizontal = UiSpacing.page))
        if (state.locationFeedback) state.locatedDate?.let { date -> Text(stringResource(R.string.history_located, date.toString()),
            color = c.primaryGreen, style = AppTextStyles.supporting, modifier = Modifier.padding(horizontal = UiSpacing.page)
                .semantics { liveRegion = LiveRegionMode.Polite }) }
        // Partly clipped clickable rows expand their minimum touch bounds on Compose 1.6.
        // Keep that expansion clear of the fixed tab controls above the list.
        Spacer(Modifier.height(UiSpacing.section))
        Row(Modifier.weight(1f)) {
            LazyColumn(modifier = Modifier.weight(1f).testTag("history-list").semantics { isTraversalGroup = true }, state = listState,
                contentPadding = PaddingValues(start = UiSpacing.page, end = if (earliest != latest) Dp.Hairline else UiSpacing.page, top = UiSpacing.item, bottom = UiSpacing.item),
                verticalArrangement = Arrangement.spacedBy(UiSpacing.section)) {
                item(key = "chart-$selectedTab") {
                    androidx.compose.runtime.key(selectedTab, profileId) {
                        HistoryLoadStatus(paged.loadState.prepend, paged::retry)
                        if (sessions.isNotEmpty()) SessionBatteryChart(sessions, isCharge, state.selectedId, state.chartOffset,
                            onSelect = { historyModel.select(type, it) },
                            onOffset = { historyModel.chartOffset(type, it) },
                            onLocate = { historyModel.locateId(type, it) }, onDetail = openDetail)
                    }
                }
                if (paged.itemCount == 0) item(key = "initial-state", contentType = "status") {
                    HistoryLoadStatus(paged.loadState.refresh, paged::retry)
                    if (paged.loadState.refresh is LoadState.NotLoading) EmptyHint(isCharge)
                }
                items(count = paged.itemCount, key = paged.itemKey { "session-${it.id}" }, contentType = { "session" }) { index ->
                    val session = paged[index] ?: return@items
                    Box(Modifier.then(if (state.selectedId == session.id)
                        Modifier.border(UiChartGeometry.gridLine, accent.copy(alpha = .55f), UiShapes.card)
                        else Modifier)) {
                        SessionCard(session, isCharge, now, openDetail)
                    }
                }
                item(key = "append-state", contentType = "status") {
                    HistoryLoadStatus(paged.loadState.append, paged::retry)
                    if (paged.itemCount > 0 && (paged.loadState.append as? LoadState.NotLoading)?.endOfPaginationReached == true) {
                        Text(stringResource(R.string.history_end), style = AppTextStyles.supporting, color = c.onSurfaceVar)
                    }
                }
            }
            if (earliest != null && latest != null && earliest < latest) {
                val days = java.time.temporal.ChronoUnit.DAYS.between(earliest, latest).toFloat()
                val dayOffset = java.time.temporal.ChronoUnit.DAYS.between(actual ?: latest, latest).toFloat().coerceIn(0f, days)
                Column(Modifier.padding(horizontal = UiSpacing.inline, vertical = UiSpacing.item), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.history_latest), color = c.onSurfaceVar, style = AppTextStyles.supporting)
                    com.abanana.abattery.presentation.components.FineSlider(dayOffset, 0f..days,
                        label = stringResource(R.string.history_date_slider),
                        onChange = { draggedDay = latest.minusDays(it.toLong()) },
                        onFinished = {
                            draggedDay?.let { historyModel.locateDate(selectedTab, it) }
                            draggedDay = null
                        }, modifier = Modifier.weight(1f), vertical = true)
                    Text(stringResource(R.string.history_earliest), color = c.onSurfaceVar, style = AppTextStyles.supporting)
                }
            }
        }
        }
        }, detail = {
            Column(Modifier.fillMaxSize()) {
                if (split) SectionHeader(label = {
                    Text(stringResource(R.string.session_detail_title), style = AppTextStyles.cardTitle,
                        color = c.onSurface, modifier = Modifier.padding(UiSpacing.item))
                }, action = {
                    if (opened != null) FineAction(stringResource(R.string.history_close_detail), closeDetail)
                })
                if (opened != null) SessionDetailContent(opened, Modifier.weight(1f), state.revision, viewModel)
                else Box(Modifier.fillMaxSize().padding(UiSpacing.page), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.history_select_detail), style = AppTextStyles.body, color = c.onSurfaceVar)
                }
            }
        })
    }
}

@Composable
private fun HistoryLoadStatus(state: LoadState, retry: () -> Unit) {
    when (state) {
        is LoadState.Loading -> Text(stringResource(R.string.history_loading), style = AppTextStyles.body,
            color = AppTheme.colors.onSurfaceVar)
        is LoadState.Error -> Column {
            Text(stringResource(R.string.history_load_error), style = AppTextStyles.body, color = AppTheme.colors.error)
            FineAction(stringResource(R.string.history_retry), retry)
        }
        is LoadState.NotLoading -> Unit
    }
}

@Composable
private fun EmptyHint(isCharge: Boolean) {
    SectionCard {
        Text(
            text = stringResource(if (isCharge) R.string.history_charge_empty else R.string.history_discharge_empty),
            style = AppTextStyles.body,
            color = AppTheme.colors.onSurfaceVar,
        )
    }
}

/** Read the session summary only; samples and app intervals load on the detail page. */
@Composable
private fun SessionCard(
    session: SessionEntity,
    isCharge: Boolean,
    now: Long,
    onOpen: (Long) -> Unit,
) {
    val c = AppTheme.colors
    val na = stringResource(R.string.value_na)
    SectionCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.session_detail_title)) { onOpen(session.id) },
        contentPadding = PaddingValues(horizontal = UiSpacing.page, vertical = UiSpacing.section),
    ) {
        SessionCardHeader(session, isCharge, now, showChevron = true)
        HorizontalDivider(
            modifier = Modifier.padding(vertical = UiSpacing.row),
            color = c.outlineVariant.copy(alpha = 0.25f),
        )
        SessionStats(listOf(
            StatCellData(stringResource(R.string.session_avg_temperature), session.avgTempDeciC?.let { "%.1f °C".format(it / 10f) } ?: na),
            StatCellData(stringResource(R.string.session_screen_on), session.screenOnRatio?.let { "%.0f%%".format(it * 100) } ?: na),
            StatCellData(stringResource(R.string.session_sample_count), session.sampleCount.toString())
        ), minCellWidth = UiLayout.historySummaryCellMinWidth)
    }
}

@Composable
internal fun SessionCardHeader(
    session: SessionEntity,
    isCharge: Boolean,
    now: Long = System.currentTimeMillis(),
    showChevron: Boolean = false,
) {
    val c = AppTheme.colors
    val context = LocalContext.current
    val na = stringResource(R.string.value_na)
    val endTs = session.endTs
    val durMs = ((endTs ?: now) - session.startTs).coerceAtLeast(0L)
    val hours = durMs / 3_600_000L
    val minutes = (durMs % 3_600_000L) / 60_000L
    val durationText = if (hours == 0L) {
        stringResource(R.string.app_usage_minutes, minutes.toInt())
    } else {
        stringResource(R.string.session_duration_compact, hours, minutes)
    }
    val minCellWidth = if (showChevron) UiLayout.historySummaryCellMinWidth else UiLayout.statCellMinWidth
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SessionStats(listOf(
                    StatCellData(stringResource(R.string.session_start_time), fmtSessionTime(context, session.startTs)),
                    StatCellData(stringResource(R.string.session_end_time),
                    endTs?.let { fmtSessionTime(context, it) } ?: stringResource(R.string.session_ongoing),
                    if (endTs == null) c.primaryGreen else null),
                ), minCellWidth = minCellWidth, maxColumns = 2)
            }
            if (showChevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.onSurfaceVar)
        }
        if (session.interrupted) {
            Text(
                stringResource(R.string.session_interrupted),
                color = c.secondary,
                style = AppTextStyles.supporting,
                modifier = Modifier.padding(top = UiSpacing.inline),
            )
        }
        Spacer(Modifier.height(if (showChevron) UiSpacing.row else UiSpacing.page))
        val deltaSoc = session.deltaSoc ?: session.endSoc?.let { end -> session.startSoc?.let { end - it } }
        val accent = if (isCharge) c.primaryGreen else c.secondary
        SessionStats(listOf(
            StatCellData(stringResource(R.string.session_duration), durationText),
            StatCellData(stringResource(R.string.session_soc_change), deltaSoc?.let {
                (if (it > 0) "+" else if (it < 0) "−" else "") + abs(it) + "%"
            } ?: na, accent),
            StatCellData(stringResource(if (isCharge) R.string.session_mah_in else R.string.session_mah_used),
                session.mahDelta?.let { (if (it == 0) "" else if (isCharge) "+" else "−") + it + " mAh" } ?: na, accent)
        ), minCellWidth = minCellWidth)
    }
}

@Composable
internal fun SessionCurves(session: SessionEntity, detail: SessionDetail) {
    val c = AppTheme.colors
    val endTs = session.endTs
    val durMs = ((endTs ?: System.currentTimeMillis()) - session.startTs).coerceAtLeast(0L)
    Column {
        if (detail.curveMah.size >= 2) {
            Spacer(Modifier.height(UiSpacing.item))
            LineChartLite(detail.curveMah, Modifier.fillMaxWidth().height(UiChartGeometry.detailCurveHeight * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)))
        }
        if (detail.screenSegments.isNotEmpty()) {
            BarCaption(stringResource(R.string.session_screen_caption))
            SegmentBar(
                spans = detail.screenSegments.filter { it.screenOn }
                    .map { it.startOffsetMs to it.endOffsetMs },
                totalMs = durMs,
                activeColor = c.primaryGreen,
            )
        }
        if (detail.appUsages.isNotEmpty()) {
            BarCaption(stringResource(R.string.session_app_caption))
            SegmentBar(
                spans = detail.appUsages.map { it.startOffsetMs to it.endOffsetMs },
                totalMs = durMs,
                activeColor = c.secondary,
            )
        }
    }
}

@Composable
internal fun SessionStatGrid(session: SessionEntity, detail: SessionDetail, isCharge: Boolean) {
    val c = AppTheme.colors
    val na = stringResource(R.string.value_na)
    val endTs = session.endTs
    val durMs = ((endTs ?: System.currentTimeMillis()) - session.startTs).coerceAtLeast(0L)
    val temps = detail.samples.mapNotNull { it.tempDeciC?.div(10f) }
    val currents = detail.samples.mapNotNull { it.currentUa?.let { ua -> abs(ua) / 1000f } }
    // µA × mV → W (A = µA/1e6, V = mV/1e3); Long math — the Int product overflows.
    val powers = detail.samples.mapNotNull { s ->
        val i = s.currentUa
        val v = s.voltageMv
        if (i != null && v != null) abs(i.toLong()) * v / 1e9f else null
    }
    val screenRatio: Double = session.screenOnRatio?.toDouble()
        ?: detail.screenSegments.filter { it.screenOn }
            .sumOf { (it.endOffsetMs - it.startOffsetMs).coerceAtLeast(0L) }
            .takeIf { durMs > 0 }
            ?.div(durMs.toDouble())
        ?: 0.0

    Spacer(Modifier.height(UiSpacing.item))
    val cells = buildList {
        add(
            StatCellData(
                stringResource(if (isCharge) R.string.session_mah_in else R.string.session_mah_used),
                session.mahDelta?.let { (if (isCharge) "+" else "−") + it } ?: na,
                if (isCharge) c.primaryGreen else c.onSurface,
            ),
        )
        if (currents.isNotEmpty()) {
            add(StatCellData(stringResource(R.string.session_avg_current), "%.0f mA".format(currents.average())))
            add(StatCellData(stringResource(R.string.session_peak_current), "%.0f mA".format(currents.max())))
        }
        if (powers.isNotEmpty()) {
            add(StatCellData(stringResource(R.string.session_avg_power), "%.1f W".format(powers.average())))
        }
        if (temps.isNotEmpty()) {
            add(
                StatCellData(
                    stringResource(R.string.session_temp_range),
                    "%.1f~%.1f°".format(temps.min(), temps.max()),
                ),
            )
        }
        add(StatCellData(stringResource(R.string.session_screen_on), "%.0f%%".format(screenRatio * 100)))
        if (isCharge && session.capacityEstMah != null) {
            add(
                StatCellData(
                    stringResource(R.string.session_capacity_est),
                    "≈${session.capacityEstMah} mAh",
                    c.primaryGreen,
                ),
            )
        }
        add(StatCellData(stringResource(R.string.session_sample_count), session.sampleCount.toString()))
        add(StatCellData(stringResource(R.string.session_max_gap), formatGapSec(session.maxGapSec)))
    }
    SessionStats(cells)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SessionStats(cells: List<StatCellData>, minCellWidth: Dp = UiLayout.statCellMinWidth,
    maxColumns: Int = 3) {
    val f = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = ((maxWidth + UiSpacing.item) / (minCellWidth * f + UiSpacing.item))
            .toInt().coerceIn(1, maxColumns)
        Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
            cells.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
                    row.forEach { StatCell(it, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

internal data class StatCellData(val label: String, val value: String, val valueColor: Color? = null)

@Composable
internal fun StatCell(cell: StatCellData, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Column(modifier) {
        Text(
            text = cell.label,
            style = AppTextStyles.supporting,
            color = c.onSurfaceVar,
            )
        Text(
            text = cell.value,
            style = AppTextStyles.value,
            color = cell.valueColor ?: c.onSurface,
            )
    }
}

@Composable
internal fun BarCaption(text: String) {
    Text(
        text = text,
        style = AppTextStyles.supporting,
        color = AppTheme.colors.onSurfaceVar,
        modifier = Modifier.padding(top = UiSpacing.row, bottom = UiSpacing.inline),
    )
}

internal fun formatGapSec(sec: Int): String = when {
    sec >= 5400 -> "%.1f h".format(sec / 3600f)
    sec >= 90 -> "%.1f min".format(sec / 60f)
    else -> "$sec s"
}

internal fun fmtSessionTime(context: Context, ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

@Composable
internal fun LineChartLite(samples: List<Float>, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val gridColor = c.outlineVariant.copy(alpha = 0.22f)
    val chartBg = c.surfaceHighest.copy(alpha = 0.35f)
    Box(
        modifier
            .fillMaxWidth()
            .background(chartBg, UiShapes.chart),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val pad = UiChartGeometry.detailCurveInset.toPx()
            val w = (size.width - pad * 2).coerceAtLeast(1f)
            val h = (size.height - pad * 2).coerceAtLeast(1f)
            for (i in 0..4) {
                val gy = pad + i * h / 4
                drawLine(
                    color = gridColor,
                    start = Offset(pad, gy),
                    end = Offset(size.width - pad, gy),
                    strokeWidth = UiChartGeometry.gridLine.toPx(),
                )
            }
            if (samples.size < 2) return@Canvas
            val minV = samples.minOrNull() ?: 0f
            val maxV = samples.maxOrNull() ?: 1f
            val inset = (maxV - minV).coerceAtLeast(1f) * 0.08f
            val lo = minV - inset
            val span = (maxV + inset - lo).coerceAtLeast(1f)
            val path = Path()
            samples.forEachIndexed { i, v ->
                val t = i / (samples.size - 1).coerceAtLeast(1).toFloat()
                val x = pad + t * w
                val y = pad + h - ((v - lo) / span) * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path,
                color = c.primaryGreen,
                style = Stroke(width = UiChartGeometry.line.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
internal fun SegmentBar(
    spans: List<Pair<Long, Long>>,
    totalMs: Long,
    activeColor: Color,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    Box(
        modifier
            .fillMaxWidth()
            .height(UiSize.heroProgress)
            .background(c.surfaceHighest.copy(alpha = 0.4f), UiShapes.material.extraSmall),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (totalMs <= 0) return@Canvas
            spans.forEach { (start, end) ->
                val left = (start.toFloat() / totalMs * size.width).coerceIn(0f, size.width)
                val right = (end.toFloat() / totalMs * size.width).coerceIn(0f, size.width)
                if (right > left) {
                    drawRect(
                        color = activeColor,
                        topLeft = Offset(left, 0f),
                        size = Size(right - left, size.height),
                    )
                }
            }
        }
    }
}
