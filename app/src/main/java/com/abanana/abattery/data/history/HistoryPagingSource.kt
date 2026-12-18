package com.abanana.abattery.data.history

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics
import kotlinx.coroutines.CancellationException

class HistoryPagingSource(
    private val repository: HistoryRepository,
    private val type: Int,
    private val profileId: String?,
) : PagingSource<HistoryCursor, SessionEntity>() {
    override suspend fun load(params: LoadParams<HistoryCursor>): LoadResult<HistoryCursor, SessionEntity> =
        RuntimeDiagnostics.measureSuspending("history.page") {
            try {
                val limit = params.loadSize.coerceIn(1, 100)
                val rows = when (params) {
                    is LoadParams.Refresh -> params.key?.let { repository.aroundSession(type, profileId, it.id, limit, it.startTs) }
                        ?: repository.page(type, profileId, limit = limit)
                    is LoadParams.Append -> repository.page(type, profileId, params.key, limit)
                    is LoadParams.Prepend -> repository.newer(type, profileId, params.key, limit)
                }
                if (rows.isEmpty()) RuntimeDiagnostics.record("history.empty_page", 0)
                val newerEnd = rows.isEmpty() || (params is LoadParams.Refresh && params.key == null) ||
                    (params is LoadParams.Prepend && rows.size < limit)
                val olderEnd = rows.isEmpty() || (params !is LoadParams.Prepend && rows.size < limit &&
                    (params !is LoadParams.Refresh || params.key == null))
                LoadResult.Page(rows,
                    prevKey = rows.firstOrNull()?.takeUnless { newerEnd }?.let(HistoryCursor::of),
                    nextKey = rows.lastOrNull()?.takeUnless { olderEnd }?.let(HistoryCursor::of))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                RuntimeDiagnostics.failure("history.page", error)
                LoadResult.Error(error)
            }
        }

    override fun getRefreshKey(state: PagingState<HistoryCursor, SessionEntity>): HistoryCursor? =
        state.anchorPosition?.let(state::closestItemToPosition)?.let(HistoryCursor::of)
}
