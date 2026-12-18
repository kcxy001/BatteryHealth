package com.abanana.abattery.data.battery

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class RefreshCacheTest {
    @Test fun foregroundPollingAndSamplerShareOneProbeUntilExpiry() {
        var now = 0L
        var probes = 0
        val cache = RefreshCache<Int>(60_000) { now }
        repeat(120) {
            assertEquals(1, cache.get { ++probes })
            now += 500
        }
        assertEquals(2, cache.get { ++probes })
        assertEquals(2, probes)
    }

    @Test fun unavailableOemReadingsAreCachedAndRetriedAfterExpiry() {
        var now = 0L
        var probes = 0
        val cache = RefreshCache<Int?>(60_000) { now }
        repeat(100) { assertNull(cache.get { probes++; null }) }
        assertEquals(1, probes)
        now = 60_000
        assertEquals(4610, cache.get { probes++; 4610 })
        assertEquals(2, probes)
    }

    @Test fun concurrentForegroundAndBackgroundCallsDoNotDuplicateProbe() {
        val cache = RefreshCache<Int>(60_000) { 0L }
        val probes = AtomicInteger()
        val executor = Executors.newFixedThreadPool(4)
        try {
            val results = executor.invokeAll(List(40) {
                Callable { cache.get { probes.incrementAndGet() } }
            })
            assertTrue(results.all { it.get() == 1 })
            assertEquals(1, probes.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun slowProbeGetsFullCacheLifetimeAfterItCompletes() {
        var now = 0L
        val cache = RefreshCache<Int>(1_000) { now }
        assertEquals(1, cache.get { now = 900; 1 })
        now = 1_000
        assertEquals(1, cache.get { 2 })
        now = 1_900
        assertEquals(2, cache.get { 2 })
    }

    @Test fun failedProbeIsRetriedInsteadOfCachingFailure() {
        val cache = RefreshCache<Int>(60_000) { 0L }
        assertTrue(runCatching { cache.get { error("temporarily unavailable") } }.isFailure)
        assertEquals(7, cache.get { 7 })
    }
}
