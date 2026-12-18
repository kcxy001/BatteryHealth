package com.abanana.abattery.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.abanana.abattery.data.battery.BatteryDataSource
import com.abanana.abattery.data.health.HealthEstimator
import com.abanana.abattery.data.profile.ProfileRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HealthCountsDataTest {
    @Test fun allSavedCountsAreSeparateFromTheTenMeasurementAggregateAndOtherProfiles() = runBlocking {
        val context = IsolatedTestContext()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.batteryDao()
            dao.upsertProfile(BatteryProfileEntity("original", "Original", 0, designCapacityMah = 5000, capacitySource = "user", createdAtMs = 0))
            dao.upsertProfile(BatteryProfileEntity("old", "Old", 0, designCapacityMah = 5000, capacitySource = "user", createdAtMs = 0))
            dao.setProfileState(BatteryProfileStateEntity(activeProfileId = "original"))
            for (id in 1..19L) {
                val start = id * 1_000_000
                val row = SessionEntity(id = id, type = 0, startTs = start, endTs = if (id == 18L) null else start + 600_000,
                    startSoc = 20, endSoc = 80, startCounterUah = 1_000_000, endCounterUah = 4_000_000,
                    mahDelta = 3000, deltaSoc = 60, avgTempDeciC = null, screenOnRatio = null, sampleCount = 2,
                    maxGapSec = 600, interrupted = false, profileId = if (id == 19L) "old" else "original",
                    capacityEstMah = 5000, healthDesignMah = 5000, healthPercent = 100f, weight = 1f, healthEstimateVersion = 3)
                dao.insertSession(row)
                if (id <= 14 || id == 19L) {
                    val evidence = JSONObject().put("measurement", JSONObject().put("startTs", start).put("endTs", start + 600_000)
                        .put("startSoc", 20).put("endSoc", 80).put("startCounterUah", 1_000_000).put("endCounterUah", 4_000_000))
                    dao.upsertSessionQuality(SessionQualityEntity(id, 2, id <= 12 || id == 19L, "", evidence.toString(), 1, 2, 1f))
                }
            }
            val counts = dao.qualityCounts("original", 0, 2, Long.MIN_VALUE)
            assertEquals(QualityCounts(17, 14, 12, 2), counts)
            val before = (1L..19L).map { dao.sessionById(it) }
            val source = BatteryDataSource(context, dao)
            val gate = DatabaseOperationGate()
            val estimator = HealthEstimator(dao, source, ProfileRepository(db, dao, source, gate), gate)
            estimator.refresh()
            val state = estimator.state.value
            assertEquals(10, state.sessionCount)
            assertEquals(12, state.explanation.eligibleSampleCount)
            assertEquals(17, state.explanation.completedSampleCount)
            assertEquals(state.explanation.completedSampleCount, state.explanation.eligibleSampleCount +
                state.explanation.excludedSampleCount + state.explanation.pendingSampleCount)
            assertEquals(5000, state.actualCapacityMah)
            assertEquals(before, (1L..19L).map { dao.sessionById(it) })
            delay(150)
        } finally { db.close(); context.cleanUp() }
    }
}
