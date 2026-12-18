package com.abanana.abattery.data.diagnostics

import kotlinx.coroutines.CancellationException

/** Fixed operation names keep both the suppression table and timing aggregates bounded. */
internal class DiagnosticRecorder(
    private val clockMs: () -> Long,
    private val sink: (String, String) -> Unit,
) {
    data class Timing(val count: Long = 0, val totalNs: Long = 0, val maxNs: Long = 0)
    private data class Notice(var atMs: Long, var suppressed: Long = 0)
    private val notices = linkedMapOf<String, Notice>()
    private val timings = linkedMapOf<String, Timing>()

    @Synchronized
    fun report(operation: String, error: Exception? = null) {
        if (error is CancellationException) throw error
        val kind = if (error == null) "unavailable" else "error"
        val key = "$operation.$kind"
        val now = clockMs()
        val previous = notices[key]
        if (previous != null && now - previous.atMs in 0 until NOTICE_INTERVAL_MS) {
            previous.suppressed++
            return
        }
        if (notices.size >= MAX_OPERATIONS && key !in notices) notices.remove(notices.keys.first())
        sink(kind, "$operation kind=$kind type=${error?.javaClass?.simpleName ?: "none"} suppressed=${previous?.suppressed ?: 0}")
        notices[key] = Notice(now)
    }

    @Synchronized
    fun timing(operation: String, elapsedNs: Long) {
        if (timings.size >= MAX_OPERATIONS && operation !in timings) return
        val previous = timings[operation] ?: Timing()
        timings[operation] = Timing(previous.count + 1, previous.totalNs + elapsedNs.coerceAtLeast(0),
            maxOf(previous.maxNs, elapsedNs))
    }

    @Synchronized fun snapshot(): Map<String, Timing> = timings.toMap()
    @Synchronized fun resetTimings() = timings.clear()

    private companion object {
        const val NOTICE_INTERVAL_MS = 60_000L
        const val MAX_OPERATIONS = 64
    }
}
