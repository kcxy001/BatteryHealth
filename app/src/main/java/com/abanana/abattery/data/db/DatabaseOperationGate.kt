package com.abanana.abattery.data.db

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Serializes collection, profile boundaries, maintenance and ZIP snapshots/imports. */
@Singleton
class DatabaseOperationGate @Inject constructor() {
    private val mutex = Mutex()
    private val mutableRevision=MutableStateFlow(0L)
    val revision: StateFlow<Long> = mutableRevision.asStateFlow()
    fun invalidate() { mutableRevision.value=mutableRevision.value+1 }
    suspend fun <T> run(block: suspend () -> T): T = mutex.withLock { block() }
}
