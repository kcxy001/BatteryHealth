package com.abanana.abattery.data.monitor

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.room.withTransaction
import com.abanana.abattery.data.db.AppDatabase
import com.abanana.abattery.data.db.BatteryDao
import com.abanana.abattery.data.db.BatterySampleEntity
import com.abanana.abattery.data.db.SessionAppUsageEntity
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.SessionSampleEntity
import com.abanana.abattery.data.battery.CurrentReading
import com.abanana.abattery.data.battery.BatteryReadings
import com.abanana.abattery.domain.model.TimePoint
import com.abanana.abattery.data.health.HealthEstimator
import com.abanana.abattery.data.db.DatabaseOperationGate
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.profile.BoundaryPreview
import com.abanana.abattery.data.db.BatteryProfileEntity
import com.abanana.abattery.data.storage.StorageRepository
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes sampling and session writes with profile changes and database maintenance. */
@Singleton
class BatteryMonitorRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: BatteryDao,
    private val healthEstimator: HealthEstimator,
    private val database: AppDatabase,
    private val profiles: ProfileRepository,
    private val storage: StorageRepository,
    private val operationGate: DatabaseOperationGate,
    private val samplingDiagnostics: com.abanana.abattery.data.diagnostics.SamplingDiagnostics =
        com.abanana.abattery.data.diagnostics.SamplingDiagnostics(context),
) {
    data class MonitorState(
        val running: Boolean = false,
        val charging: Boolean = false,
        val todaySamples: Int = 0,
        val openSessionMahIn: Int? = null,
        val openSessionStartTs: Long? = null,
        val lastSampleTs: Long? = null,
    )

    data class ScreenSegment(val startOffsetMs: Long, val endOffsetMs: Long, val screenOn: Boolean)

    data class SessionDetail(
        val samples: List<SessionSampleEntity>,
        val screenSegments: List<ScreenSegment>,
        val curveMah: List<Float>,
        val appUsages: List<SessionAppUsageEntity>,
    )

    private val systemAccess: MonitorSystemAccess = AndroidMonitorSystemAccess(context)
    private val usageReader = SessionUsageReader(context, systemAccess)
    private val _state = MutableStateFlow(MonitorState())
    val state: StateFlow<MonitorState> = _state.asStateFlow()

    private var openCharge: SessionEntity? = null
    private var openDischarge: SessionEntity? = null
    private var sampleCurrentAvailability = com.abanana.abattery.data.diagnostics.CurrentAvailability.NOT_PROVIDED
    private var lastSampleTs = 0L
    private var lastSampleScreenOn = false
    private var pendingHealthSessionId: Long? = null
    private var retryHealthRefresh = false
    // Plug edges can transiently flip the flag; require consecutive confirmation.
    private var stableCharging: Boolean? = null
    private var candidateCharging: Boolean? = null
    private var candidateStreak = 0
    private var lastStateFlipMs = 0L

    // Broadcasts, alarms and the loop can race; all session state transitions share this lock.
    private val sampleMutex = Mutex()

    private fun readSample(): BatterySampleEntity {
        val intent = BatteryReadings.stickyBatteryIntent(context)

        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val soc = if (scale > 0 && level >= 0) level * 100 / scale else null
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it >= 0 }
        val tempDeciC = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it in -400..1000 }

        val bm = context.getSystemService(BatteryManager::class.java)
        val counterUah = readChargeCounterUah(bm)
        val observed = BatteryReadings.currentObservation(bm)
        val current = CurrentReading.observe(observed.value, plugged, status, System.currentTimeMillis())
        val currentUa = current.value
        sampleCurrentAvailability = when {
            observed.failed -> com.abanana.abattery.data.diagnostics.CurrentAvailability.READ_ERROR
            observed.value == null -> com.abanana.abattery.data.diagnostics.CurrentAvailability.NOT_PROVIDED
            current.blindWindow -> com.abanana.abattery.data.diagnostics.CurrentAvailability.BLIND_WINDOW
            current.value == null -> com.abanana.abattery.data.diagnostics.CurrentAvailability.INVALID
            else -> com.abanana.abattery.data.diagnostics.CurrentAvailability.AVAILABLE
        }

        return BatterySampleEntity(
            timestampMs = System.currentTimeMillis(),
            soc = soc,
            chargeCounterUah = counterUah,
            currentUa = currentUa,
            voltageMv = voltageMv,
            tempDeciC = tempDeciC,
            chargeStatus = status,
            plugged = plugged,
            screenOn = false,
        )
    }

    private fun readChargeCounterUah(bm: BatteryManager?): Long? {
        if (bm == null) return null
        return try {
            BatteryReadings.chargeCounterUah(bm).takeIf { it > 0 }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            RuntimeDiagnostics.unavailable("sample.charge_counter")
            null
        }
    }

    suspend fun onSample(screenOn: Boolean): Long = writeSessions {
        val now = System.currentTimeMillis()
        if (now-lastSampleTs in 0 until 1000L) lastSampleTs else onSampleLocked(screenOn)
    }

    private suspend fun <T> writeSessions(refreshAlways: Boolean = false, write: suspend () -> T): T {
        val waitingAt = SystemClock.elapsedRealtimeNanos()
        val committed = sampleMutex.withLock {
            RuntimeDiagnostics.record("sample.lock_wait", SystemClock.elapsedRealtimeNanos() - waitingAt)
            val result = try {
                RuntimeDiagnostics.measureSuspending("sample.write") { operationGate.run { write() } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                RuntimeDiagnostics.failure("sample.commit", error)
                throw error
            }
            // Detach the work before releasing the lock so another entry cannot consume it twice.
            Triple(result, pendingHealthSessionId, refreshAlways || retryHealthRefresh || pendingHealthSessionId != null)
                .also { pendingHealthSessionId = null; retryHealthRefresh = false }
        }
        if (committed.third) {
            try { healthEstimator.refresh(committed.second) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                sampleMutex.withLock {
                    retryHealthRefresh = true
                    if (pendingHealthSessionId == null) pendingHealthSessionId = committed.second
                }
                RuntimeDiagnostics.failure("sample.health_refresh", error)
                throw error
            }
        }
        return committed.first
    }

    private suspend fun onSampleLocked(screenOn: Boolean): Long {
        val now = System.currentTimeMillis()
        val raw = readSample()
        val chargingNow = raw.chargeStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            raw.chargeStatus == BatteryManager.BATTERY_STATUS_FULL ||
            raw.plugged != 0
        val charging = confirmChargingState(chargingNow, now)
        val sample = raw.copy(screenOn = screenOn, currentUa = sanitizedCurrent(raw.currentUa, now))
        samplingDiagnostics.record(if (sample.currentUa == null && raw.currentUa != null)
            com.abanana.abattery.data.diagnostics.CurrentAvailability.BLIND_WINDOW else sampleCurrentAvailability, now)
        dao.insertSample(sample)
        RuntimeDiagnostics.record("sample.insert", 0)

        // Wall-clock rollback starts a separate interrupted activity instead of negative durations.
        val activities=listOfNotNull(openCharge ?: dao.openSession(SessionEntity.TYPE_CHARGE),
            openDischarge ?: dao.openSession(SessionEntity.TYPE_DISCHARGE))
        for(activity in activities) if(now<activity.lastSampleTs) {
            val last=dao.recentSessionSamples(activity.id,1).firstOrNull()
            val terminal=sample.copy(timestampMs=activity.lastSampleTs,soc=last?.soc,
                chargeCounterUah=last?.chargeCounterUah)
            backfillAppUsage(closeSession(activity,terminal,maxOf(activity.startTs,activity.lastSampleTs),interrupted=true))
            if(activity.type==SessionEntity.TYPE_CHARGE) openCharge=null else openDischarge=null
        }

        if (charging) {
            openDischarge?.let {
                val closed = closeSession(it, sample, now)
                openDischarge = null
                backfillAppUsage(closed)
            }
            if (openCharge == null) {
                openCharge = adoptOrCreateSession(SessionEntity.TYPE_CHARGE, sample, now)
            }
            openCharge = openCharge?.let { updateOpenSession(it, sample, screenOn, now) }
        } else {
            openCharge?.let {
                val closed = closeSession(it, sample, now)
                openCharge = null
                backfillAppUsage(closed)
            }
            if (openDischarge == null) {
                openDischarge = adoptOrCreateSession(SessionEntity.TYPE_DISCHARGE, sample, now)
            }
            openDischarge = openDischarge?.let { updateOpenSession(it, sample, screenOn, now) }
        }

        lastSampleTs = now
        lastSampleScreenOn = screenOn
        publishState(charging, now)
        return now
    }

    private fun confirmChargingState(charging: Boolean, now: Long): Boolean {
        val stable = stableCharging
        if (stable == null) {
            stableCharging = charging
            return charging
        }
        if (stable == charging) {
            candidateCharging = null
            candidateStreak = 0
            return stable
        }
        if (candidateCharging == charging) {
            candidateStreak++
        } else {
            candidateCharging = charging
            candidateStreak = 1
        }
        if (candidateStreak >= STATE_CONFIRM_SAMPLES) {
            stableCharging = charging
            lastStateFlipMs = now
            candidateCharging = null
            candidateStreak = 0
            return charging
        }
        return stable
    }

    // Plug-edge current spikes persist briefly after a confirmed state flip.
    private fun sanitizedCurrent(currentUa: Int?, now: Long): Int? =
        if (currentUa != null && now - lastStateFlipMs < CURRENT_BLIND_MS) null else currentUa

    /** Called from service start: adopt sessions that survived a process death. */
    suspend fun adoptOpenSessionsIfNeeded() {
        writeSessions { adoptOpenSessionsLocked() }
    }

    private suspend fun adoptOpenSessionsLocked() {
        val now = System.currentTimeMillis()
        val sample = readSample()
        val charging = sample.chargeStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            sample.chargeStatus == BatteryManager.BATTERY_STATUS_FULL ||
            sample.plugged != 0
        stableCharging = charging
        if (charging) {
            openDischarge = dao.openSession(SessionEntity.TYPE_DISCHARGE)
            openDischarge?.let {
                dao.updateSession(it.copy(endTs = now, interrupted = true, lastSampleTs = now))
                backfillAppUsage(it.copy(endTs = now))
            }
            openDischarge = null
            if (openCharge == null) {
                openCharge = adoptOrCreateSession(SessionEntity.TYPE_CHARGE, sample, now)
                openCharge = openCharge?.let { updateOpenSession(it, sample, false, now) }
            }
        } else {
            openCharge = dao.openSession(SessionEntity.TYPE_CHARGE)
            openCharge?.let {
                val closed = closeSession(it, sample, now, interrupted = true)
                backfillAppUsage(closed)
            }
            openCharge = null
            if (openDischarge == null) {
                openDischarge = adoptOrCreateSession(SessionEntity.TYPE_DISCHARGE, sample, now)
                openDischarge = openDischarge?.let { updateOpenSession(it, sample, false, now) }
            }
        }
        publishState(charging, now)
    }

    private suspend fun adoptOrCreateSession(type: Int, sample: BatterySampleEntity, now: Long): SessionEntity {
        val activeProfileId = profiles.activeProfile().id
        val existing = dao.openSession(type)
        if (existing != null && existing.profileId == activeProfileId) {
            // Same physical plug/unplug period; the process-death gap stays in maxGapSec.
            val gapSec = ((now - existing.lastSampleTs) / 1000L).toInt().coerceAtLeast(0)
            val patched = existing.copy(maxGapSec = maxOf(existing.maxGapSec, gapSec), lastSampleTs = now)
            dao.updateSession(patched)
            return patched
        }
        if(existing != null) {
            // A stale activity from another profile can never become the new battery's live activity.
            dao.updateSession(existing.copy(endTs=maxOf(existing.startTs,existing.lastSampleTs),
                interrupted=true,crossesProfileBoundary=true))
            operationGate.invalidate()
        }
        val row = SessionEntity(
            profileId = activeProfileId,
            type = type,
            startTs = now,
            endTs = null,
            startSoc = sample.soc,
            endSoc = null,
            startCounterUah = sample.chargeCounterUah,
            endCounterUah = null,
            mahDelta = null,
            deltaSoc = null,
            avgTempDeciC = null,
            screenOnRatio = null,
            sampleCount = 0,
            maxGapSec = 0,
            interrupted = false,
            lastSampleTs = now,
        )
        val id = dao.insertSession(row)
        return row.copy(id = id)
    }

    private suspend fun updateOpenSession(
        session: SessionEntity,
        sample: BatterySampleEntity,
        screenOn: Boolean,
        now: Long,
    ): SessionEntity {
        dao.insertSessionSample(
            SessionSampleEntity(
                sessionId = session.id,
                ts = now,
                soc = sample.soc,
                chargeCounterUah = sample.chargeCounterUah,
                currentUa = sample.currentUa,
                voltageMv = sample.voltageMv,
                tempDeciC = sample.tempDeciC,
                screenOn = screenOn,
            ),
        )

        val updated = SessionTransitions.accumulate(session, sample, screenOn, now)
        dao.updateSession(updated)
        return updated
    }

    private suspend fun closeSession(
        session: SessionEntity,
        sample: BatterySampleEntity,
        now: Long,
        interrupted: Boolean = false,
    ): SessionEntity {
        val closed = SessionTransitions.close(session, sample, now, interrupted)
        dao.updateSession(closed)
        operationGate.invalidate()
        if (closed.type == SessionEntity.TYPE_CHARGE && closed.mahDelta != null) {
            pendingHealthSessionId=closed.id
        }
        return closed
    }

    private suspend fun publishState(charging: Boolean, now: Long) {
        val open = openCharge
        val mahIn = open?.let {
            SessionTransitions.deltaMah(SessionEntity.TYPE_CHARGE, it.startCounterUah, readChargeCounterUah(readBm()))
        }
        val midnight = LocalDay.start(now)
        val todaySamples = dao.sampleCountSince(midnight)
        _state.update { it.copy(
            charging = charging,
            todaySamples = todaySamples,
            openSessionMahIn = mahIn,
            openSessionStartTs = open?.startTs,
            lastSampleTs = now,
        ) }
    }

    suspend fun refreshTodaySamples() {
        val count = dao.sampleCountSince(LocalDay.start(System.currentTimeMillis()))
        _state.update { it.copy(todaySamples = count) }
    }

    private fun readBm(): BatteryManager? = context.getSystemService(BatteryManager::class.java)

    fun markRunning(running: Boolean) {
        _state.update { it.copy(running = running) }
    }

    fun currentIntervalMs(): Long {
        val settings=MonitorPreferences.settings(context)
        return when {
            _state.value.charging -> settings.chargeIntervalSec*1000L
            lastSampleScreenOn -> settings.screenOnIntervalSec*1000L
            else -> settings.screenOffIntervalSec*1000L
        }
    }

    suspend fun pruneIfNeeded() {
        storage.maintain()
    }

    fun notificationLine(): String? {
        val s = _state.value
        return when {
            !s.running -> null
            s.charging && s.openSessionMahIn != null -> "+${s.openSessionMahIn} mAh"
            else -> null
        }
    }

    fun observeRecentSessions(type: Int, limit: Int): Flow<List<SessionEntity>> =
        dao.observeRecentSessions(type, limit)

    suspend fun sessionById(id: Long): SessionEntity? = dao.sessionById(id)

    suspend fun completedSessionCounts(): Pair<Int, Int> =
        dao.completedSessionCount(SessionEntity.TYPE_CHARGE) to
            dao.completedSessionCount(SessionEntity.TYPE_DISCHARGE)

    suspend fun sessionDetail(session: SessionEntity): SessionDetail {
        val samples = dao.sessionSamples(session.id)
        val segments = mutableListOf<ScreenSegment>()
        if (samples.isNotEmpty()) {
            val startTs = samples.first().ts
            var segStart = 0L
            var segOn = samples.first().screenOn
            for (i in 1 until samples.size) {
                if (samples[i].screenOn != segOn) {
                    segments += ScreenSegment(segStart, samples[i].ts - startTs, segOn)
                    segStart = samples[i].ts - startTs
                    segOn = samples[i].screenOn
                }
            }
            segments += ScreenSegment(segStart, samples.last().ts - startTs, segOn)
        }
        val curve = samples.mapNotNull { it.currentUa?.let { ua -> abs(ua) / 1000f } }
        val appUsages = dao.appUsages(session.id)
        return SessionDetail(samples, segments, curve, appUsages)
    }

    suspend fun chartSeriesSince(sinceMs: Long): Pair<List<TimePoint>, List<TimePoint>> {
        val samples = dao.samplesSince(sinceMs)
        val currents = samples.map { s ->
            val gap = if (s.plugged != 0 || s.screenOn) 90_000L else 300_000L
            TimePoint(s.timestampMs, CurrentReading.normalize(s.currentUa, s.chargeStatus)?.div(1000f), gap)
        }
        val temperatures = samples.map { s ->
            val gap = if (s.plugged != 0 || s.screenOn) 90_000L else 300_000L
            TimePoint(s.timestampMs, s.tempDeciC?.div(10f), gap)
        }
        return currents to temperatures
    }

    fun chartPreference(key: String, fallback: String): String = MonitorPreferences.chartPreference(context, key, fallback)
    fun saveChartPreference(key: String, value: String) = MonitorPreferences.saveChartPreference(context, key, value)

    fun hasUsageAccess(): Boolean = systemAccess.hasUsageAccess()

    fun usageAccessIntent(): Intent = systemAccess.usageAccessIntent()

    private suspend fun backfillAppUsage(session: SessionEntity) {
        val rows = usageReader.read(session)
        if (rows.isNotEmpty()) dao.insertAppUsages(rows)
    }

    fun startService() = systemAccess.startService()

    fun stopService() {
        systemAccess.stopService()
        markRunning(false)
    }

    fun hidePersistentNotification(): Boolean = systemAccess.hidePersistentNotification()

    fun setHidePersistentNotification(hide: Boolean) =
        systemAccess.setHidePersistentNotification(hide, _state.value.running)

    fun notificationChannelSettingsIntent(): Intent = systemAccess.notificationChannelSettingsIntent()

    suspend fun onSampleThrottled(screenOn: Boolean) {
        writeSessions {
            val now=System.currentTimeMillis()
            if (now-lastSampleTs !in 0 until currentIntervalMs()) onSampleLocked(screenOn)
        }
    }

    /** Past boundaries require the exact reviewed preview. Local activity is split atomically. */
    suspend fun replaceBattery(name: String, capacityMah: Int, effectiveFromMs: Long,
        notes: String = "", confirmedPreview: BoundaryPreview? = null): BatteryProfileEntity = writeSessions(refreshAlways = true) {
            database.withTransaction {
                val now=System.currentTimeMillis()
                val sample=readSample().copy(screenOn=lastSampleScreenOn)
                // Read persisted activity too, even when monitoring was stopped/process recreated.
                val live=listOfNotNull(openCharge ?: dao.openSession(SessionEntity.TYPE_CHARGE),
                    openDischarge ?: dao.openSession(SessionEntity.TYPE_DISCHARGE))
                val result=profiles.replaceLocked(name,capacityMah,effectiveFromMs,notes,confirmedPreview)
                for (session in live) {
                    if (session.startTs < effectiveFromMs && session.endTs == null) {
                        val boundarySample=if (now-effectiveFromMs<=5000L) sample else {
                            val last=dao.recentSessionSamples(session.id,1).firstOrNull()
                            sample.copy(soc=last?.soc,chargeCounterUah=last?.chargeCounterUah)
                        }
                        val closed=closeSession(session.copy(crossesProfileBoundary=now-effectiveFromMs>5000L),
                            boundarySample,now,interrupted=true)
                        backfillAppUsage(closed)
                    } else if (session.endTs == null) {
                        closeSession(session.copy(profileId=result.id),sample,now,interrupted=true)
                    }
                }
                openCharge=null;openDischarge=null
                // Switching a profile never re-enables collection; opening uses existing running state only.
                if (MonitorPreferences.enabled(context)) {
                    val charging=stableCharging ?: (sample.plugged!=0)
                    val fresh=adoptOrCreateSession(if(charging) 0 else 1,sample,now)
                    val updated=updateOpenSession(fresh,sample,lastSampleScreenOn,now)
                    if(charging) openCharge=updated else openDischarge=updated
                    publishState(charging,now)
                }
                operationGate.invalidate()
                result
            }
    }

    fun isIgnoringBatteryOptimizations(): Boolean = systemAccess.isIgnoringBatteryOptimizations()

    fun ignoreBatteryOptimizationsIntent(): Intent = systemAccess.ignoreBatteryOptimizationsIntent()

    private companion object {
        const val STATE_CONFIRM_SAMPLES = 2
        const val CURRENT_BLIND_MS = 20_000L
    }
}
