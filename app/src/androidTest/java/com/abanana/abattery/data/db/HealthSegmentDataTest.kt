package com.abanana.abattery.data.db

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abanana.abattery.data.battery.BatteryDataSource
import com.abanana.abattery.data.backup.BackupRepository
import com.abanana.abattery.data.health.*
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.storage.StorageRepository
import kotlinx.coroutines.runBlocking
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Replays desensitized recordings into isolated databases, never into a phone's app database. */
@RunWith(AndroidJUnit4::class)
class HealthSegmentDataTest {
    private fun session(id: Long) = if (id == 65L) SessionEntity(id = 65, type = 0,
        startTs = 1673323847840, endTs = 1673334750611, startSoc = 36, endSoc = 81,
        startCounterUah = 1664000, endCounterUah = 3806000, mahDelta = 2142, deltaSoc = 45,
        avgTempDeciC = null, screenOnRatio = null, sampleCount = 740, maxGapSec = 15,
        interrupted = false, profileId = "new", lastSampleTs = 1673334750611) else SessionEntity(id = 67, type = 0,
        startTs = 1673351281890, endTs = 1673356576341, startSoc = 37, endSoc = 100,
        startCounterUah = 1710000, endCounterUah = 4737000, mahDelta = 3027, deltaSoc = 63,
        avgTempDeciC = null, screenOnRatio = null, sampleCount = 359, maxGapSec = 15,
        interrupted = false, profileId = "new", lastSampleTs = 1673356576341)

    private suspend fun seed(dao: BatteryDao) {
        dao.upsertProfile(BatteryProfileEntity("new", "New", 0, designCapacityMah = 4795,
            capacitySource = "user", createdAtMs = 0))
        dao.setProfileState(BatteryProfileStateEntity(activeProfileId = "new"))
        for (sid in listOf(65L, 67L)) {
            dao.insertSession(session(sid))
            val points = InstrumentationRegistry.getInstrumentation().context.assets.open("phone-charge-session$sid.tsv")
                .bufferedReader().use { reader -> reader.readLines().drop(1).map { line ->
                    val c = line.split('\t')
                    SessionSampleEntity(sessionId = sid, ts = c[1].toLong(), soc = c[2].toInt(),
                        chargeCounterUah = c[3].toLong(), currentUa = null, voltageMv = null,
                        tempDeciC = null, screenOn = false)
                } }
            for (point in points) dao.insertSessionSample(point)
            dao.upsertSessionQuality(SessionQualityEntity(sid, 1, false, "counter_reversed", "{}", 1, points.size, 1f))
        }
    }

    @Test fun oldCachedExclusionsAreReevaluatedAndHealthUsesSegmentsWithoutChangingRawRecords() = runBlocking {
        val context = IsolatedTestContext()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.batteryDao(); seed(dao)
            val originals = listOf(65L, 67L).associateWith { dao.sessionById(it)!! }
            val gate = DatabaseOperationGate(); val source = BatteryDataSource(context, dao)
            val profiles = ProfileRepository(db, dao, source, gate)
            val estimator = HealthEstimator(dao, source, profiles, gate)
            estimator.refresh()
            assertEquals(2, estimator.state.value.sessionCount)
            assertEquals(4772, estimator.state.value.actualCapacityMah)
            assertEquals(100, estimator.state.value.healthPercent)
            for (sid in listOf(65L, 67L)) {
                val saved = dao.sessionById(sid)!!
                val q = dao.sessionQuality(sid)!!
                assertEquals(2, q.version); assertTrue(q.eligible)
                val m = ChargeMeasurement.fromEvidence(q.evidence)!!
                assertTrue(m.isPartial(saved))
                assertEquals(if (sid == 65L) 4732 else 4811, saved.capacityEstMah)
                assertEquals(.85f, saved.weight!!, 0f)
                assertEquals(originals[sid], saved.copy(capacityEstMah = null, weight = null,
                    healthDesignMah = null, healthPercent = null, healthEstimateVersion = null, healthBackfilled = null))
                assertEquals(originals[sid]!!.sampleCount, dao.sessionSamples(sid).size)
            }
            assertEquals(2, dao.healthEligibleSessionsForProfile("new", 0, 10, 2, 10).size)
            assertTrue(dao.healthEligibleSessionsForProfile("old", 0, 10, 2, 10).isEmpty())
        } finally { db.close(); context.cleanUp() }
    }

    @Test fun backupAcceptsV2QualityAndPreservesTheRawSessionAndSegmentSnapshot() = runBlocking {
        val context = IsolatedTestContext()
        val sourceDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val targetDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val archive = File(context.filesDir, "segment-backup.zip")
        fun backup(db: AppDatabase): BackupRepository {
            val dao = db.batteryDao(); val gate = DatabaseOperationGate()
            val profiles = ProfileRepository(db, dao, BatteryDataSource(context, dao), gate)
            return BackupRepository(context, db, dao, gate, profiles, StorageRepository(context, db, dao, gate))
        }
        try {
            val dao = sourceDb.batteryDao(); seed(dao)
            val gate = DatabaseOperationGate(); val source = BatteryDataSource(context, dao)
            HealthEstimator(dao, source, ProfileRepository(sourceDb, dao, source, gate), gate).refresh()
            backup(sourceDb).createToUri(Uri.fromFile(archive))
            val restore = backup(targetDb).restore(Uri.fromFile(archive), confirmedRetention = true)
            assertTrue(restore.added > 0)
            for (sid in listOf(65L, 67L)) {
                val original = dao.sessionById(sid)!!
                val restored = targetDb.batteryDao().sessionByUuid(original.uuid)!!
                assertEquals(original, restored.copy(id = original.id))
                assertEquals(original.sampleCount, targetDb.batteryDao().sessionSamples(restored.id).size)
                // Restores invalidate derived quality so remapped IDs/details are reevaluated.
                assertNull(targetDb.batteryDao().sessionQuality(restored.id))
            }
        } finally { sourceDb.close(); targetDb.close(); archive.delete(); context.cleanUp() }
    }

    @Test fun malformedMeasurementEvidenceDoesNotCreateAnEstimate() {
        assertNull(ChargeMeasurement.fromEvidence("{}"))
        assertNull(ChargeMeasurement.fromEvidence("not json"))
        val json = JSONObject().put("measurement", JSONObject().put("startTs", 10).put("endTs", 20)
            .put("startSoc", 20).put("endSoc", 21).put("startCounterUah", 1000000).put("endCounterUah", 1050000))
        assertNull(ChargeMeasurement.fromEvidence(json.toString()))
    }
}
