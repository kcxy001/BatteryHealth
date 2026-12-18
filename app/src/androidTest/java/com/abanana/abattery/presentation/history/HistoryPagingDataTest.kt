package com.abanana.abattery.presentation.history

import androidx.lifecycle.viewModelScope
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.PagingConfig
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.abanana.abattery.data.db.*
import com.abanana.abattery.data.history.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryPagingDataTest {
    private fun session(id: Long, ended: Boolean = true) = SessionEntity(id = id, type = 0,
        startTs = id / 3 * 1000, endTs = if (ended) id / 3 * 1000 + 500 else null,
        startSoc = 20, endSoc = 80, startCounterUah = 1_000_000, endCounterUah = 4_000_000,
        mahDelta = 3000, deltaSoc = 60, avgTempDeciC = 250f, screenOnRatio = 0f,
        sampleCount = 2, maxGapSec = 15, interrupted = false, uuid = "paging-$id")

    private suspend fun page(source: HistoryPagingSource, params: PagingSource.LoadParams<HistoryCursor>):
        PagingSource.LoadResult.Page<HistoryCursor, SessionEntity> =
        source.load(params) as PagingSource.LoadResult.Page<HistoryCursor, SessionEntity>

    @Test fun completeTraversalHasStableTiesNoDuplicatesAndTerminalKeys() = runBlocking {
        val context = IsolatedTestContext()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.batteryDao()
            for (id in 1..205L) dao.insertSession(session(id))
            val source = HistoryPagingSource(HistoryRepository(dao, DatabaseOperationGate()), 0, null)
            var current = page(source, PagingSource.LoadParams.Refresh(null, 80, false))
            assertNull(current.prevKey)
            val all = current.data.toMutableList()
            var requests = 1
            while (current.nextKey != null) {
                current = page(source, PagingSource.LoadParams.Append(current.nextKey!!, 80, false))
                all += current.data
                requests++
            }
            assertEquals((205L downTo 1).toList(), all.map { it.id })
            assertEquals(205, all.map { it.id }.toSet().size)
            assertEquals(3, requests)
        } finally { db.close(); context.cleanUp() }
    }

    @Test fun locatedWindowLoadsBothDirectionsAndRefreshUsesTheVisibleRecord() = runBlocking {
        val context = IsolatedTestContext()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.batteryDao()
            for (id in 1..205L) dao.insertSession(session(id))
            val source = HistoryPagingSource(HistoryRepository(dao, DatabaseOperationGate()), 0, null)
            val current = page(source, PagingSource.LoadParams.Refresh(HistoryCursor.of(dao.sessionById(100)!!), 80, false))
            val index = current.data.indexOfFirst { it.id == 100L }
            assertTrue(index >= 0)
            val key = source.getRefreshKey(PagingState(listOf(current), index, PagingConfig(80), 0))
            assertEquals(100L, key?.id)
            val newer = page(source, PagingSource.LoadParams.Prepend(current.prevKey!!, 80, false))
            val older = page(source, PagingSource.LoadParams.Append(current.nextKey!!, 80, false))
            val combined = newer.data + current.data + older.data
            assertEquals(combined.size, combined.map { it.id }.toSet().size)
            assertEquals(combined.sortedWith(compareByDescending<SessionEntity> { it.startTs }.thenByDescending { it.id }), combined)
            dao.deleteSessions(listOf(100))
            val deletedAnchor = page(source, PagingSource.LoadParams.Refresh(key, 80, false))
            assertTrue(deletedAnchor.data.any { it.id == 101L })
            assertFalse("A removed refresh anchor must not jump to the newest page", deletedAnchor.data.any { it.id == 205L })
        } finally { db.close(); context.cleanUp() }
    }

    @Test fun activeSamplingDoesNotRefreshClosedHistoryAndSavedRowsStillUpdate() = runBlocking {
        val context = IsolatedTestContext()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        var model: HistoryViewModel? = null
        try {
            val dao = db.batteryDao()
            dao.insertSession(session(1))
            dao.insertSession(session(2, ended = false))
            val vm = HistoryViewModel(HistoryRepository(dao, DatabaseOperationGate()), dao).also { model = it }
            withTimeout(5000) { while (vm.windows.value.getValue(0).loading || vm.windows.value.getValue(0).rows.isEmpty()) delay(20) }
            delay(150)
            val revision = vm.windows.value.getValue(0).revision
            repeat(20) { dao.updateSession(session(2, ended = false).copy(sampleCount = it + 3)) }
            delay(250)
            assertEquals(revision, vm.windows.value.getValue(0).revision)
            dao.updateSession(session(1).copy(sampleCount = 99))
            withTimeout(5000) { while (vm.windows.value.getValue(0).rows.first().sampleCount != 99) delay(20) }
            assertFalse(vm.windows.value.getValue(0).loading)
        } finally { model?.viewModelScope?.cancel(); db.close(); context.cleanUp() }
    }
}
