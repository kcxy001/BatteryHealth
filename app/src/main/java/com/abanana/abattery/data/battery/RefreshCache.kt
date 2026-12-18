package com.abanana.abattery.data.battery

/** Shares slow probes between foreground readings and the background sampler. */
internal class RefreshCache<T>(private val refreshMs: Long, private val clock: () -> Long) {
    private data class Entry<T>(val value: T, val loadedAtMs: Long)
    private var entry: Entry<T>? = null

    @Synchronized
    fun get(load: () -> T): T {
        val now = clock()
        entry?.let { cached ->
            if (now - cached.loadedAtMs in 0 until refreshMs) return cached.value
        }
        // Cache unavailable results too: inaccessible OEM files should not be
        // probed twice a second. A thrown loader is retried on the next call.
        val value = load()
        entry = Entry(value, clock())
        return value
    }
}
