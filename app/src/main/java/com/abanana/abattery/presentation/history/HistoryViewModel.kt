package com.abanana.abattery.presentation.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import com.abanana.abattery.data.db.BatteryDao
import com.abanana.abattery.data.db.HistoryBounds
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.history.HistoryCursor
import com.abanana.abattery.data.history.HistoryPagingSource
import com.abanana.abattery.data.history.HistoryRepository
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class HistoryWindow(
    /** Independent overview window; the list is owned by Paging. */
    val rows: List<SessionEntity> = emptyList(),
    val bounds: HistoryBounds = HistoryBounds(0, null, null),
    val anchorId: Long? = null,
    val anchorOffset: Int = 0,
    val selectedId: Long? = null,
    val targetId: Long? = null,
    val revision: Long = 0,
    val scrollRevision: Long = 0,
    val loading: Boolean = false,
    val locating: Boolean = false,
    val error: Boolean = false,
    val removed: Boolean = false,
    val actualDate: LocalDate? = null,
    val chartOffset: Int = 0,
    val locatedDate: LocalDate? = null,
    val locationRevision: Long = 0,
    val locationFeedback: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: HistoryRepository,
    private val dao: BatteryDao,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private fun restored(type: Int): HistoryWindow {
        val anchor = savedState.get<Long>("anchor-$type")
        return HistoryWindow(anchorId = anchor, targetId = anchor,
            anchorOffset = savedState["offset-$type"] ?: 0,
            selectedId = savedState["selected-$type"], chartOffset = savedState["chart-$type"] ?: 0,
            actualDate = savedState.get<String>("date-$type")?.let(LocalDate::parse))
    }
    private val mutable = MutableStateFlow(mapOf(0 to restored(0), 1 to restored(1)))
    val windows = mutable.asStateFlow()
    private val profile = MutableStateFlow(savedState.get<String>("profile"))
    private data class Request(val profileId: String?, val anchor: HistoryCursor?, val serial: Long = 0)
    private val requests = (0..1).associateWith { type ->
        MutableStateFlow(Request(profile.value, mutable.value.getValue(type).anchorId?.let { HistoryCursor(0, it) }))
    }
    private val sources = ConcurrentHashMap<Int, HistoryPagingSource>()
    private val loaded = (0..1).associateWith { MutableStateFlow<List<SessionEntity>>(emptyList()) }
    private val pages = (0..1).associateWith { type -> requests.getValue(type).flatMapLatest { request ->
        Pager(PagingConfig(pageSize = 80, initialLoadSize = 80, prefetchDistance = 12,
            maxSize = MAX_CACHE, enablePlaceholders = false), initialKey = request.anchor) {
            HistoryPagingSource(repository, type, request.profileId).also { sources[type] = it }
        }.flow
    }.cachedIn(viewModelScope) }
    fun paging(type: Int) = pages.getValue(type)
    private val locationJobs = mutableMapOf<Int, Job>()
    private val feedbackJobs = mutableMapOf<Int, Job>()
    private val refreshJobs = mutableMapOf<Int, Job>()
    var selectedTab: Int
        get() = savedState["tab"] ?: 0
        set(value) { savedState["tab"] = value }

    init {
        for (type in 0..1) {
            viewModelScope.launch {
                profile.collectLatest { id ->
                    combine(dao.observeHistoryBounds(type, id).distinctUntilChanged(), repository.revision) { bounds, revision -> bounds to revision }
                        .distinctUntilChanged().collectLatest { refresh(type) }
                }
            }
            viewModelScope.launch {
                loaded.getValue(type).map { it.map(SessionEntity::id) }.distinctUntilChanged().collectLatest { ids ->
                    if (ids.isEmpty()) return@collectLatest
                    dao.observeHistoryRows(ids).distinctUntilChanged().collect { rows ->
                        if (loaded.getValue(type).value.map(SessionEntity::id) != ids) return@collect
                        if (rows != loaded.getValue(type).value.sortedWith(compareByDescending<SessionEntity> { it.startTs }.thenByDescending { it.id })) {
                            sources[type]?.invalidate()
                            update(type) { it.copy(revision = it.revision + 1) }
                        }
                    }
                }
            }
            viewModelScope.launch {
                windows.map { it.getValue(type).rows.map(SessionEntity::id) }.distinctUntilChanged().collectLatest { ids ->
                    if (ids.isEmpty()) return@collectLatest
                    dao.observeHistoryRows(ids).distinctUntilChanged().collect { rows ->
                        if (mutable.value.getValue(type).rows.map(SessionEntity::id) != ids) return@collect
                        val visible = rows.filter { valid(it, type, profile.value) }
                        update(type) { it.copy(rows = visible, revision = it.revision + if (it.rows == visible) 0 else 1) }
                    }
                }
            }
        }
    }

    fun range(id: String?) {
        if (profile.value == id) return
        locationJobs.values.forEach { it.cancel() }
        feedbackJobs.values.forEach { it.cancel() }
        refreshJobs.values.forEach { it.cancel() }
        savedState["profile"] = id
        mutable.value = mapOf(0 to HistoryWindow(), 1 to HistoryWindow())
        for (type in 0..1) {
            loaded.getValue(type).value = emptyList()
            requests.getValue(type).update { Request(id, null, it.serial + 1) }
            save(type)
        }
        profile.value = id
    }

    private fun update(type: Int, transform: (HistoryWindow) -> HistoryWindow) {
        mutable.update { it + (type to transform(it.getValue(type))) }
    }
    private fun save(type: Int) {
        val state = mutable.value.getValue(type)
        savedState["anchor-$type"] = state.anchorId
        savedState["offset-$type"] = state.anchorOffset
        savedState["selected-$type"] = state.selectedId
        savedState["chart-$type"] = state.chartOffset
        savedState["date-$type"] = state.actualDate?.toString()
    }

    fun refresh(type: Int) {
        refreshJobs[type]?.cancel()
        refreshJobs[type] = viewModelScope.launch {
            val id = profile.value
            val state = mutable.value.getValue(type)
            if (state.rows.isEmpty()) update(type) { it.copy(loading = true) }
            try {
                val bounds = repository.bounds(type, id)
                val anchor = state.anchorId?.let { dao.sessionById(it) }?.takeIf { valid(it, type, id) }
                val removed = state.anchorId != null && anchor == null
                val target = anchor ?: if (removed) state.actualDate?.let { repository.locateDate(type, id, it)?.session } else null
                val chartTarget = state.selectedId?.let { dao.sessionById(it) }?.takeIf { valid(it, type, id) } ?: target
                val rows = chartTarget?.let { repository.aroundSession(type, id, it.id) } ?: repository.page(type, id)
                if (profile.value != id) return@launch
                if (mutable.value.getValue(type).scrollRevision != state.scrollRevision) {
                    update(type) { it.copy(bounds = bounds, revision = it.revision + 1) }
                    sources[type]?.invalidate()
                    return@launch
                }
                update(type) { it.copy(rows = rows, bounds = bounds, revision = it.revision + 1,
                    removed = removed, error = false, actualDate = it.actualDate ?: rows.firstOrNull()?.startTs?.let(::localDay)) }
                if (removed && target != null) requestPosition(type, target, feedback = false, removed = true)
                else sources[type]?.invalidate()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                RuntimeDiagnostics.failure("history.metadata", error)
                update(type) { it.copy(error = true) }
            } finally { if (profile.value == id) update(type) { it.copy(loading = false) } }
        }
    }

    fun loaded(type: Int, rows: List<SessionEntity>) { loaded.getValue(type).value = rows.take(MAX_CACHE) }
    fun visible(type: Int, id: Long?, offset: Int, date: LocalDate?) {
        if (id == null) return
        update(type) { it.copy(anchorId = id, anchorOffset = offset, actualDate = date ?: it.actualDate) }
        save(type)
    }
    fun positioned(type: Int, revision: Long) {
        update(type) { if (it.scrollRevision == revision) it.copy(targetId = null) else it }
    }
    fun select(type: Int, id: Long) {
        update(type) { it.copy(selectedId = id) }
        save(type)
        if (mutable.value.getValue(type).rows.none { it.id == id }) viewModelScope.launch {
            val profileId = profile.value
            try {
                val rows = repository.aroundSession(type, profileId, id)
                if (profile.value == profileId && mutable.value.getValue(type).selectedId == id) {
                    update(type) { it.copy(rows = rows, chartOffset = 0) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { RuntimeDiagnostics.failure("history.chart_window", error) }
        }
    }
    fun chartOffset(type: Int, offset: Int) { update(type) { it.copy(chartOffset = offset) }; save(type) }

    private fun valid(row: SessionEntity, type: Int, id: String?) =
        row.type == type && row.endTs != null && (id == null || row.profileId == id)
    private fun locate(type: Int, find: suspend (String?) -> SessionEntity?) {
        locationJobs[type]?.cancel()
        locationJobs[type] = viewModelScope.launch {
            val id = profile.value
            update(type) { it.copy(locating = true) }
            try {
                val target = find(id) ?: return@launch
                val rows = repository.aroundSession(type, id, target.id)
                if (id != profile.value) return@launch
                update(type) { it.copy(rows = rows, error = false, chartOffset = 0) }
                requestPosition(type, target, feedback = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                RuntimeDiagnostics.failure("history.locate", error)
                update(type) { it.copy(error = true) }
            } finally { if (id == profile.value) update(type) { it.copy(locating = false) } }
        }
    }
    fun locateDate(type: Int, date: LocalDate) = locate(type) { repository.locateDate(type, it, date)?.session }
    fun locateId(type: Int, id: Long) = locate(type) { profileId ->
        val row = dao.sessionById(id)?.takeIf { valid(it, type, profileId) }
        row ?: mutable.value.getValue(type).actualDate?.let { repository.locateDate(type, profileId, it)?.session }
    }
    private fun requestPosition(type: Int, row: SessionEntity, feedback: Boolean, removed: Boolean = false) {
        val day = localDay(row.startTs)
        update(type) { it.copy(targetId = row.id, anchorId = row.id, anchorOffset = 0,
            selectedId = row.id, actualDate = day, removed = removed, scrollRevision = it.scrollRevision + 1,
            locatedDate = if (feedback) day else it.locatedDate,
            locationRevision = it.locationRevision + if (feedback) 1 else 0,
            locationFeedback = feedback) }
        requests.getValue(type).update { Request(profile.value, HistoryCursor.of(row), it.serial + 1) }
        save(type)
        if (feedback) {
            feedbackJobs[type]?.cancel()
            feedbackJobs[type] = viewModelScope.launch { delay(3000); update(type) { it.copy(locationFeedback = false) } }
        }
    }

    companion object {
        const val MAX_CACHE = 240
        fun localDay(timestamp: Long): LocalDate = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
    }
}
