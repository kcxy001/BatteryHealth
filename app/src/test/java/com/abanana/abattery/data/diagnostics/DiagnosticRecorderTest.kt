package com.abanana.abattery.data.diagnostics

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class DiagnosticRecorderTest {
    @Test fun unavailableAndFailuresAreIndependentAndReportSuppressedCount() {
        var now = 0L
        val messages = mutableListOf<String>()
        val recorder = DiagnosticRecorder({ now }) { kind, message -> messages += "$kind $message" }
        repeat(120) { recorder.report("battery.metadata") }
        recorder.report("battery.metadata", IllegalStateException("private details"))
        assertEquals(2, messages.size)
        assertFalse(messages.joinToString().contains("private details"))
        now = 60_000
        recorder.report("battery.metadata")
        assertTrue(messages.last().contains("suppressed=119"))
    }

    @Test fun cancellationIsRethrownWithoutLogging() {
        var logged = false
        val recorder = DiagnosticRecorder({ 0L }) { _, _ -> logged = true }
        val cancelled = CancellationException("cancel")
        try { recorder.report("health.refresh", cancelled); fail("Cancellation swallowed") }
        catch (caught: CancellationException) { assertSame(cancelled, caught) }
        assertFalse(logged)
    }

    @Test fun aggregateTimingKeepsCountTotalAndMaximum() {
        val recorder = DiagnosticRecorder({ 0L }) { _, _ -> }
        recorder.timing("battery.dumpsys", 100)
        recorder.timing("battery.dumpsys", 300)
        assertEquals(DiagnosticRecorder.Timing(2, 400, 300), recorder.snapshot()["battery.dumpsys"])
        recorder.resetTimings()
        assertTrue(recorder.snapshot().isEmpty())
    }
}
