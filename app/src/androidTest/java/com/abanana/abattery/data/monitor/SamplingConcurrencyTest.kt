package com.abanana.abattery.data.monitor

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.abanana.abattery.data.battery.BatteryDataSource
import com.abanana.abattery.data.db.*
import com.abanana.abattery.data.health.HealthEstimator
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.storage.StorageRepository
import com.abanana.abattery.data.backup.BackupRepository
import android.net.Uri
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.Collections
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SamplingConcurrencyTest {
    private class PausedQualityDao(private val delegate: BatteryDao) : BatteryDao by delegate {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        override suspend fun qualitySamplePage(sessionId: Long, afterTs: Long, afterId: Long,
            limit: Int): List<SessionSampleEntity> {
            entered.complete(Unit)
            release.await()
            return delegate.qualitySamplePage(sessionId, afterTs, afterId, limit)
        }
    }

    private class Fixture {
        val context = IsolatedTestContext()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dao = db.batteryDao()
        val paused = PausedQualityDao(dao)
        val gate = DatabaseOperationGate()
        val battery = BatteryDataSource(context, dao)
        val profiles = ProfileRepository(db, dao, battery, gate)
        val health = HealthEstimator(paused, battery, profiles, gate)
        val monitor = BatteryMonitorRepository(context, dao, health, db, profiles,
            StorageRepository(context, db, dao, gate), gate)

        suspend fun seed(): Long {
            dao.upsertProfile(BatteryProfileEntity("original", "Original", 0,
                designCapacityMah = 5000, capacitySource = "user", createdAtMs = 0))
            dao.setProfileState(BatteryProfileStateEntity(activeProfileId = "original"))
            val start = System.currentTimeMillis() - 1_200_000
            val id = dao.insertSession(SessionEntity(type = 0, startTs = start, endTs = start + 600_000,
                startSoc = 20, endSoc = 80, startCounterUah = 1_000_000, endCounterUah = 4_000_000,
                mahDelta = 3000, deltaSoc = 60, avgTempDeciC = 250f, screenOnRatio = 0f,
                sampleCount = 2, maxGapSec = 600, interrupted = false, lastSampleTs = start + 600_000))
            for (i in 0..1) dao.insertSessionSample(SessionSampleEntity(sessionId = id,
                ts = start + i * 600_000, soc = 20 + i * 60, chargeCounterUah = 1_000_000L + i * 3_000_000L,
                currentUa = null, voltageMv = null, tempDeciC = null, screenOn = false))
            return id
        }

        suspend fun close() {
            paused.release.complete(Unit)
            // Let the existing bounded backfill worker observe its empty queue before closing Room.
            delay(150)
            db.close()
            context.cleanUp()
        }
    }

    @Test fun concurrentEntrypointsCommitOnlyOneSample() = runBlocking {
        val f = Fixture()
        try {
            f.seed()
            coroutineScope { List(24) { async(Dispatchers.IO) { f.monitor.onSampleThrottled(true) } }.awaitAll() }
            assertEquals(1, f.dao.sampleCountSince(0))
            assertEquals(1, f.dao.samplesSince(0).size)
        } finally { f.close() }
    }

    @Test fun slowHealthRefreshDoesNotBlockNextSample() = runBlocking {
        val f = Fixture()
        try {
            val id = f.seed()
            val refresh = async(Dispatchers.IO) { f.health.refresh(id) }
            withTimeout(5000) { f.paused.entered.await() }
            val sampled = withTimeoutOrNull(800) { f.monitor.onSampleThrottled(true); true } ?: false
            f.paused.release.complete(Unit)
            withTimeout(5000) { refresh.await() }
            assertTrue("Sampling waited for slow health computation", sampled)
        } finally { f.close() }
    }

    @Test fun profileSwitchDuringRefreshRejectsOldResultsAndPreservesSnapshots() = runBlocking {
        val f = Fixture()
        var observer: Job? = null
        try {
            val id = f.seed()
            val original = f.dao.sessionById(id)!!
            val switchedFlag = AtomicBoolean(false)
            val staleStates = Collections.synchronizedList(mutableListOf<HealthEstimator.HealthState>())
            observer = launch(Dispatchers.Unconfined) {
                f.health.state.collect {
                    if (switchedFlag.get() && it.updatedAtMs > 0 && it.profileId == "original") staleStates += it
                }
            }
            val refresh = async(Dispatchers.IO) { f.health.refresh(id) }
            withTimeout(5000) { f.paused.entered.await() }
            val replacement = async(Dispatchers.IO) {
                f.monitor.replaceBattery("Replacement", 4500, System.currentTimeMillis())
            }
            val switched = withTimeoutOrNull(800) {
                f.profiles.observeActiveProfile().first { it.id != "original" }
            }
            switchedFlag.set(switched != null)
            f.paused.release.complete(Unit)
            withTimeout(5000) { refresh.await(); replacement.await() }
            assertNotNull("Profile switch waited for slow health computation", switched)
            assertEquals(switched!!.id, f.health.state.value.profileId)
            assertEquals(original, f.dao.sessionById(id))
            assertTrue("An old profile result was published after switching", staleStates.isEmpty())
        } finally { observer?.cancelAndJoin(); f.close() }
    }

    @Test fun backupRestoreCanCommitDuringRefreshWithoutOverwritingHistoricalSnapshots() = runBlocking {
        val f = Fixture()
        try {
            val id = f.seed()
            val archived = f.dao.sessionById(id)!!.copy(id = 0, uuid = "immutable-snapshot",
                capacityEstMah = 4900, healthDesignMah = 5000, healthPercent = 98f,
                healthEstimateVersion = 3, healthBackfilled = false, weight = 1f)
            val savedId = f.dao.insertSession(archived)
            val backup = BackupRepository(f.context, f.db, f.dao, f.gate, f.profiles,
                StorageRepository(f.context, f.db, f.dao, f.gate))
            val file = File(f.context.filesDir, "concurrent-restore.zip")
            backup.createToUri(Uri.fromFile(file))
            val refresh = async(Dispatchers.IO) { f.health.refresh(id) }
            withTimeout(5000) { f.paused.entered.await() }
            val restored = withTimeoutOrNull(800) { backup.restore(Uri.fromFile(file), confirmedRetention = true) }
            f.paused.release.complete(Unit)
            withTimeout(5000) { refresh.await() }
            assertNotNull("Restore waited for slow health computation", restored)
            assertEquals(archived.copy(id = savedId), f.dao.sessionById(savedId))
            assertNotNull(f.dao.sessionQuality(id))
        } finally { f.close() }
    }
}
