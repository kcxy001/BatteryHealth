package com.abanana.abattery.data.diagnostics

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONArray

enum class CurrentAvailability { AVAILABLE, BLIND_WINDOW, NOT_PROVIDED, READ_ERROR, INVALID }

@Singleton
class SamplingDiagnostics @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("sampling_diagnostics", Context.MODE_PRIVATE)
    private val hours = linkedMapOf<Long, LongArray>()
    private var firstObservedMs = preferences.getLong("first_observed_ms", 0)
    private var lastFlushMs = 0L
    init {
        try {
            val data = JSONArray(preferences.getString("hours", "[]"))
            for (i in 0 until minOf(data.length(), 169)) {
                val row = data.getJSONArray(i)
                hours[row.getLong(0)] = LongArray(CurrentAvailability.entries.size) { row.optLong(it + 1) }
            }
        } catch (error: Exception) { RuntimeDiagnostics.failure("sampling.diagnostics_read", error) }
    }

    @Synchronized fun record(status: CurrentAvailability, nowMs: Long) {
        if (firstObservedMs == 0L) firstObservedMs = nowMs
        val hour = nowMs / HOUR_MS
        hours.getOrPut(hour) { LongArray(CurrentAvailability.entries.size) }[status.ordinal]++
        hours.keys.removeAll { it < hour - 167 || it > hour }
        if (nowMs - lastFlushMs !in 0 until 60_000L) {
            val data = JSONArray()
            hours.forEach { (at, counts) -> data.put(JSONArray().put(at).also { row -> counts.forEach { row.put(it) } }) }
            preferences.edit { putLong("first_observed_ms", firstObservedMs); putString("hours", data.toString()) }
            lastFlushMs = nowMs
        }
    }

    @Synchronized fun snapshot(nowMs: Long): Snapshot {
        val counts = LongArray(CurrentAvailability.entries.size)
        hours.filterKeys { it in nowMs / HOUR_MS - 167..nowMs / HOUR_MS }.values.forEach { row ->
            counts.indices.forEach { counts[it] += row[it] }
        }
        return Snapshot(firstObservedMs.takeIf { it > 0 }, counts.toList())
    }
    data class Snapshot(val firstObservedMs: Long?, val counts: List<Long>)
    private companion object { const val HOUR_MS = 3_600_000L }
}
