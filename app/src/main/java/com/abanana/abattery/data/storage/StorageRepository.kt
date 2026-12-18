package com.abanana.abattery.data.storage

import android.content.Context
import androidx.room.withTransaction
import com.abanana.abattery.data.db.*
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.data.monitor.MonitorSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class StorageState(
    val usedBytes: Long = 0,
    val limitBytes: Long = MonitorSettings.DEFAULT.logLimitBytes,
    val maintenance: Boolean = false,
    val deletedSessions: Int = 0,
    val unreachable: Boolean = false,
)

data class StorageDiagnostics(val mainBytes: Long, val walBytes: Long, val shmBytes: Long,
    val occupiedBytes: Long, val autoVacuum: Int, val checkpointBusy: Int,
    val checkpointLogPages: Int, val checkpointedPages: Int)

@Singleton
class StorageRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val dao: BatteryDao,
    private val gate: DatabaseOperationGate,
) {
    private val mutable = MutableStateFlow(StorageState())
    val state: StateFlow<StorageState> = mutable.asStateFlow()
    private var lastCheckMs = 0L
    private var lastVacuumMs = 0L
    private var lastCheckpointBusy = 0
    private var lastCheckpointLogPages = 0
    private var lastCheckpointedPages = 0
    fun sizeBytes(): Long {
        val name=db.openHelper.databaseName ?: return 0L
        val main = context.getDatabasePath(name)
        return sequenceOf(main,File(main.path+"-wal"),File(main.path+"-shm")).filter { it.exists() }.sumOf { it.length() }
    }
    suspend fun refresh(): StorageState = withContext(Dispatchers.IO) {
        mutable.value = mutable.value.copy(usedBytes=sizeBytes(), limitBytes=MonitorPreferences.settings(context).logLimitBytes)
        mutable.value
    }
    suspend fun diagnostics(): StorageDiagnostics = withContext(Dispatchers.IO) {
        val name=db.openHelper.databaseName
        val main=if(name==null) null else context.getDatabasePath(name)
        val autoVacuum=db.openHelper.readableDatabase.query("PRAGMA auto_vacuum").use {it.moveToFirst();it.getInt(0)}
        StorageDiagnostics(main?.length() ?: 0, main?.let {File(it.path+"-wal").length()} ?: 0,
            main?.let {File(it.path+"-shm").length()} ?: 0,occupiedBytes(),autoVacuum,
            lastCheckpointBusy,lastCheckpointLogPages,lastCheckpointedPages)
    }

    /** Conservative protected-data floor; never approves a limit beneath known protected data. */
    suspend fun validateLimitMb(limitMb: Int) = withContext(Dispatchers.IO) {
        require(limitMb in 1..10000) { "invalid_log_limit" }
        val since = System.currentTimeMillis()-PROTECTED_MS
        val sqlite = db.openHelper.readableDatabase
        val required = sqlite.query("""SELECT
            (SELECT COUNT(*)*512 FROM sessions WHERE endTs IS NULL OR endTs >= $since) +
            (SELECT COUNT(*)*160 FROM session_samples WHERE sessionId IN (SELECT id FROM sessions WHERE endTs IS NULL OR endTs >= $since)) +
            (SELECT COUNT(*)*160 FROM session_app_usage WHERE sessionId IN (SELECT id FROM sessions WHERE endTs IS NULL OR endTs >= $since)) +
            (SELECT COUNT(*)*160 FROM battery_samples WHERE timestampMs >= $since) + 262144""").use { it.moveToFirst();it.getLong(0) }
        require(limitMb*1_000_000L >= required) { "protected_data_limit:${(required+999999)/1000000}" }
    }

    suspend fun maintain(force: Boolean = false): StorageState = withContext(Dispatchers.IO) {
        gate.run {
            val now = System.currentTimeMillis()
            if (!force && now-lastCheckMs in 0 until 60*60*1000L) return@run refresh()
            lastCheckMs = now
            val limit = MonitorPreferences.settings(context).logLimitBytes
            mutable.value = mutable.value.copy(maintenance=true,limitBytes=limit)
            var deleted = 0
            try {
                dao.pruneSamplesBefore(now-AppDatabase.BUFFER_RETENTION_MS)
                // Explicit ID batches avoid deleting an activity that started before a cutoff.
                while (true) {
                    val ids = dao.deletableSessionIds(now-AppDatabase.SESSION_RETENTION_MS,200)
                    if (ids.isEmpty()) break
                    deleted += deleteBatch(ids)
                }
                checkpoint()
                var occupied = occupiedBytes()
                // Latch pressure: auto-vacuum may shrink the file beneath the cap before the 75% target.
                val capacityPressure=sizeBytes()>limit
                val requestedTarget=MonitorPreferences.settings(context).logTargetBytes
                // Occupied pages exclude SHM/WAL, while the advertised target includes them.
                val name=db.openHelper.databaseName
                val shmBytes=if(name==null) 0L else File(context.getDatabasePath(name).path+"-shm").length()
                val overhead=shmBytes.coerceAtLeast(32768L)+4096L
                val target = (requestedTarget-overhead).coerceAtLeast(262144)
                if(capacityPressure) {
                    dao.pruneSamplesBefore(now-PROTECTED_MS)
                    checkpoint()
                    occupied=occupiedBytes()
                }
                var batches = 0
                while (capacityPressure && occupied>target && batches++<100) {
                    val ids = dao.deletableSessionIds(now-PROTECTED_MS,100)
                    if (ids.isEmpty()) break
                    deleted += deleteBatch(ids)
                    checkpoint()
                    occupied = occupiedBytes()
                }
                // VACUUM only when deletion/free pages can make a meaningful physical difference.
                if ((deleted>0 || occupied<sizeBytes()*8/10) &&
                    (capacityPressure || now-lastVacuumMs>24*60*60*1000L)) {
                    db.openHelper.writableDatabase.execSQL("VACUUM")
                    lastVacuumMs=now
                    checkpoint()
                }
                // Physical verification is authoritative; perform at most two bounded correction passes.
                var corrections=0
                while(capacityPressure && sizeBytes()>requestedTarget && corrections++<2 && batches<100) {
                    val actual=diagnostics()
                    if(actual.checkpointBusy!=0) break // A retained WAL cannot be fixed by deleting more history.
                    val ids=dao.deletableSessionIds(now-PROTECTED_MS,100)
                    if(ids.isEmpty()) break
                    deleted+=deleteBatch(ids);batches++
                    checkpoint()
                    db.openHelper.writableDatabase.execSQL("VACUUM")
                    lastVacuumMs=now
                    checkpoint()
                }
                mutable.value=StorageState(sizeBytes(),limit,false,deleted,sizeBytes()>limit)
                if(deleted>0) gate.invalidate()
            } finally {
                mutable.value=mutable.value.copy(maintenance=false,usedBytes=sizeBytes())
            }
            mutable.value
        }
    }
    private suspend fun deleteBatch(ids: List<Long>): Int = db.withTransaction {
        dao.deleteSamplesFor(ids);dao.deleteUsagesFor(ids);dao.deleteQuality(ids);dao.deleteSessions(ids)
    }
    private fun checkpoint() {
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
            if(it.moveToFirst()) {lastCheckpointBusy=it.getInt(0);lastCheckpointLogPages=it.getInt(1);lastCheckpointedPages=it.getInt(2)}
        }
    }
    private fun occupiedBytes(): Long {
        val sqlite=db.openHelper.readableDatabase
        fun scalar(q:String)=sqlite.query(q).use { it.moveToFirst();it.getLong(0) }
        return (scalar("PRAGMA page_count")-scalar("PRAGMA freelist_count"))*scalar("PRAGMA page_size")
    }
    companion object { const val PROTECTED_MS=24L*60*60*1000 }
}
