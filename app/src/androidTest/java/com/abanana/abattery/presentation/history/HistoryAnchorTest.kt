package com.abanana.abattery.presentation.history

import androidx.room.Room
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.abanana.abattery.data.db.AppDatabase
import com.abanana.abattery.data.db.DatabaseOperationGate
import com.abanana.abattery.data.db.IsolatedTestContext
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.history.HistoryRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** The tab position anchor must survive viewport emissions it cannot resolve and later data changes. */
@RunWith(AndroidJUnit4::class)
class HistoryAnchorTest {
    private val context = IsolatedTestContext()
    @After fun cleanTestContext() { context.cleanUp() }

    private fun database() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private fun session(id: Long, time: Long, type: Int = 0) = SessionEntity(
        id = id, type = type, startTs = time, endTs = time + 600000, startSoc = 20, endSoc = 80,
        startCounterUah = 1000000, endCounterUah = 3766000, mahDelta = 2766, deltaSoc = 60,
        avgTempDeciC = 250f, screenOnRatio = 0.5f, sampleCount = 2, maxGapSec = 15,
        interrupted = false, activeMs = 600000, lastSampleTs = time + 600000,
        healthDesignMah = 4610, healthPercent = 100f, capacityEstMah = 4610, weight = 1f,
        healthEstimateVersion = 2, healthBackfilled = false, profileId = "original", uuid = "test-$id-$time")

    private suspend fun await(timeoutMs: Long = 5000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(50)
        }
        fail("condition not met within ${timeoutMs}ms")
    }

    @Test fun locateKeepsAnchorThroughUnresolvableViewportEmissionAndDataChange() = runBlocking {
        val db = database()
        var model: HistoryViewModel? = null
        try {
            val dao = db.batteryDao()
            val gate = DatabaseOperationGate()
            val base = LocalDate.of(2025, 10, 25).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val ids = (1..200L).map { id ->
                val time = base + (id - 1) * 1800000L
                dao.insertSession(session(id, time)); id
            }
            val vm = HistoryViewModel(HistoryRepository(dao, gate), dao).also { model = it }
            await { vm.windows.value.getValue(0).rows.isNotEmpty() }
            vm.locateDate(0, LocalDate.of(2025, 10, 25))
            await { vm.windows.value.getValue(0).locationRevision > 0 }
            val anchor = vm.windows.value.getValue(0).targetId
            assertEquals("locate must anchor the earliest session", 1L, anchor)
            val revisionBefore = vm.windows.value.getValue(0).revision

            // The chart header at the viewport top emits an unresolvable position; it must not drop the anchor.
            vm.visible(0, null, 0, null)

            dao.insertSession(session(999, base + 200L * 1800000L))
            await { vm.windows.value.getValue(0).revision > revisionBefore }

            val after = vm.windows.value.getValue(0)
            assertEquals("anchor must survive the emission and the data change", anchor, after.anchorId)
            assertEquals("reload must stay centred on the anchor", anchor, after.targetId)
            assertTrue("window must still contain the anchored record", after.rows.any { it.id == anchor })
        } finally {
            model?.viewModelScope?.cancel()
            db.close()
        }
    }

    @Test fun recreatedModelReloadsTheLocatedWindowAndEachTabsSmallState() = runBlocking {
        val db = database()
        val models = mutableListOf<HistoryViewModel>()
        try {
            val dao = db.batteryDao()
            val base = LocalDate.of(2025, 10, 25).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            for (id in 1..200L) dao.insertSession(session(id, base + (id - 1) * 1800000L))
            dao.insertSession(session(1001, base, type = 1))
            val handle = SavedStateHandle()
            val repository = HistoryRepository(dao, DatabaseOperationGate())
            val first = HistoryViewModel(repository, dao, handle).also(models::add)
            first.range("original")
            await { first.windows.value.getValue(0).rows.isNotEmpty() && !first.windows.value.getValue(0).loading }
            first.locateDate(0, LocalDate.of(2025, 10, 25))
            await { first.windows.value.getValue(0).locationRevision > 0 }
            first.visible(0, 1, 37, LocalDate.of(2025, 10, 25))
            first.select(1, 1001)
            first.chartOffset(1, 65)
            first.selectedTab = 1
            first.viewModelScope.cancel()
            val restored = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
            val second = HistoryViewModel(repository, dao, restored).also(models::add)
            second.range("original")
            await { second.windows.value.getValue(0).rows.isNotEmpty() && !second.windows.value.getValue(0).loading }
            assertEquals(1, second.selectedTab)
            val charge = second.windows.value.getValue(0)
            assertEquals(1L, charge.anchorId)
            assertEquals(37, charge.anchorOffset)
            assertTrue(charge.rows.any { it.id == 1L })
            assertEquals(1001L, second.windows.value.getValue(1).selectedId)
            assertEquals(65, second.windows.value.getValue(1).chartOffset)
            assertTrue("transient location feedback is not replayed", !charge.locationFeedback)
            second.range("absent-profile")
            await { !second.windows.value.getValue(0).loading && !second.windows.value.getValue(1).loading }
            assertTrue(second.windows.value.values.all { it.rows.isEmpty() && it.anchorId == null && it.selectedId == null })
        } finally {
            models.forEach { it.viewModelScope.cancel() }
            db.close()
        }
    }
}
