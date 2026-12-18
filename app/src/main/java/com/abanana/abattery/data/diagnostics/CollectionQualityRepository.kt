package com.abanana.abattery.data.diagnostics

import android.content.Context
import android.util.AtomicFile
import com.abanana.abattery.data.db.BatteryDao
import com.abanana.abattery.data.db.DatabaseOperationGate
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

@Singleton
class CollectionQualityRepository @Inject constructor(@ApplicationContext context: Context,
    private val dao: BatteryDao, private val gate: DatabaseOperationGate) {
    private val file = AtomicFile(File(context.filesDir, "collection-quality.json"))
    private val mutable = MutableStateFlow(read())
    val state = mutable.asStateFlow()
    private val mutex = Mutex()
    private var revision = Long.MIN_VALUE

    suspend fun refresh() = mutex.withLock {
        val now = System.currentTimeMillis()
        val version = gate.revision.value
        if (revision == version && mutable.value?.computedAtMs?.let { now - it in 0 until 60_000L } == true) return@withLock
        try {
            val accumulators = listOf(1, 7).map { CollectionQualityAccumulator(now - it * 86_400_000L, now) }
            var afterTs = Long.MIN_VALUE
            var afterId = Long.MIN_VALUE
            while (true) {
                currentCoroutineContext().ensureActive()
                val page = dao.collectionSamplePage(now - 7 * 86_400_000L, now, afterTs, afterId, 1000)
                page.forEach { row ->
                    val s = row.sample
                    val mode = if (row.sessionType == 0) 0 else if (s.screenOn) 1 else 2
                    val reading = CollectionReading(s.id, s.sessionId, s.ts, mode, s.soc, s.chargeCounterUah,
                        s.voltageMv, s.tempDeciC, s.currentUa)
                    accumulators.forEach { it.accept(reading) }
                }
                if (page.size < 1000) break
                afterTs = page.last().sample.ts
                afterId = page.last().sample.id
            }
            val result = CollectionQualitySnapshot(now, dao.lastCollectionSampleTime(), accumulators.map { it.finish() })
            if (gate.revision.value != version) return@withLock
            mutable.value = result
            revision = version
            write(result)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { RuntimeDiagnostics.failure("sampling.summary", error) }
    }

    private fun modeJson(m: CollectionModeSummary) = JSONObject().put("mode", m.mode).put("total", m.total).put("valid", m.valid)
        .put("p50", m.p50Sec ?: JSONObject.NULL).put("p90", m.p90Sec ?: JSONObject.NULL).put("longest", m.longestGapSec)
        .put("gaps", m.majorGaps).put("fields", JSONArray(m.availability))
    private fun write(snapshot: CollectionQualitySnapshot) {
        val data = JSONObject().put("at", snapshot.computedAtMs).put("last", snapshot.lastSampleMs ?: JSONObject.NULL)
            .put("windows", JSONArray().also { windows -> snapshot.windows.forEach { w -> windows.put(JSONObject()
                .put("from", w.fromMs).put("until", w.untilMs).put("last", w.lastSampleMs ?: JSONObject.NULL)
                .put("total", w.total).put("valid", w.valid).put("longest", w.longestGapSec)
                .put("modes", JSONArray().also { modes -> w.modes.forEach { modes.put(modeJson(it)) } })) } })
        val output = file.startWrite()
        try { output.write(data.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }
    private fun read(): CollectionQualitySnapshot? {
        if (!file.baseFile.exists()) return null
        return try {
            val root = JSONObject(String(file.readFully(), Charsets.UTF_8))
            val array = root.getJSONArray("windows")
            require(array.length() == 2)
            CollectionQualitySnapshot(root.getLong("at"), root.nullableLong("last"), (0..1).map { index ->
                val w = array.getJSONObject(index)
                val modes = w.getJSONArray("modes")
                require(modes.length() == 3)
                CollectionWindowSummary(w.getLong("from"), w.getLong("until"), w.nullableLong("last"),
                    w.getInt("total"), w.getInt("valid"), w.getLong("longest"), (0..2).map { i ->
                        val m = modes.getJSONObject(i)
                        val fields = m.getJSONArray("fields")
                        CollectionModeSummary(m.getInt("mode"), m.getInt("total"), m.getInt("valid"),
                            m.nullableLong("p50")?.toInt(), m.nullableLong("p90")?.toInt(), m.getLong("longest"),
                            m.getInt("gaps"), (0..4).map(fields::getInt))
                    })
            })
        } catch (error: Exception) { RuntimeDiagnostics.failure("sampling.summary_read", error); null }
    }
    private fun JSONObject.nullableLong(key: String) = if (isNull(key)) null else getLong(key)
}
