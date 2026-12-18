// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.battery

import android.content.Intent
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abanana.abattery.data.battery.BatteryDataSource
import com.abanana.abattery.data.db.SessionEntity
import com.abanana.abattery.data.db.BatteryDao
import com.abanana.abattery.data.db.BatteryProfileEntity
import com.abanana.abattery.data.db.SessionQualityEntity
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.monitor.MonitorPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import com.abanana.abattery.data.health.DrainEstimator
import com.abanana.abattery.data.health.HealthEstimator
import com.abanana.abattery.data.monitor.BatteryMonitorRepository
import com.abanana.abattery.data.monitor.BatteryMonitorRepository.SessionDetail
import com.abanana.abattery.domain.model.BatteryInfo
import com.abanana.abattery.domain.model.BatteryChargeStatus
import com.abanana.abattery.domain.model.ChartRange
import com.abanana.abattery.domain.model.HealthPoint
import com.abanana.abattery.domain.model.TimePoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.abanana.abattery.data.diagnostics.RuntimeDiagnostics

data class HistoryState(
    val chargeSessions: List<SessionEntity> = emptyList(),
    val dischargeSessions: List<SessionEntity> = emptyList(),
    val chargeTotal: Int = 0,
    val dischargeTotal: Int = 0,
)

/** Only fields needed by status cards, independent of changing current/voltage. */
data class BatteryStatus(val percent: Int, val chargeStatus: BatteryChargeStatus, val isCharging: Boolean)

data class SessionDetailData(
    val session: SessionEntity,
    val detail: SessionDetail,
    val profile: BatteryProfileEntity? = null,
    val quality: SessionQualityEntity? = null,
)

@HiltViewModel
class BatteryViewModel @Inject constructor(
    private val batteryDataSource: BatteryDataSource,
    private val monitorRepository: BatteryMonitorRepository,
    private val healthEstimator: HealthEstimator,
    private val drainEstimator: DrainEstimator,
    private val profiles: ProfileRepository,
    private val dao: BatteryDao,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _batteryInfo = MutableStateFlow<BatteryInfo?>(null)
    val batteryInfo = _batteryInfo.asStateFlow()
    val batteryStatus = batteryInfo.map { info ->
        info?.let { BatteryStatus(it.percent, it.chargeStatus, it.isCharging) }
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val liveCurrent = MutableStateFlow<List<TimePoint>>(emptyList())
    private val liveTemperature = MutableStateFlow<List<TimePoint>>(emptyList())
    private val archiveCurrent = MutableStateFlow<List<TimePoint>>(emptyList())
    private val archiveTemperature = MutableStateFlow<List<TimePoint>>(emptyList())
    val currentSeries = combine(archiveCurrent, liveCurrent, ::mergeSeries)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val temperatureSeries = combine(archiveTemperature, liveTemperature, ::mergeSeries)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _currentRange = MutableStateFlow(ChartRange.fromName(
        monitorRepository.chartPreference("current_range", "TEN_MINUTES"), ChartRange.TEN_MINUTES))
    val currentRange = _currentRange.asStateFlow()
    private val _temperatureRange = MutableStateFlow(ChartRange.fromName(
        monitorRepository.chartPreference("temperature_range", "HOUR"), ChartRange.HOUR))
    val temperatureRange = _temperatureRange.asStateFlow()
    private val _smoothingDays = MutableStateFlow(monitorRepository.chartPreference("health_smoothing", "0").toIntOrNull()?.coerceIn(0, 30) ?: 0)
    val smoothingDays = _smoothingDays.asStateFlow()
    private val _measurementColor = MutableStateFlow(com.abanana.abattery.data.health.HealthChartColors.normalize(
        monitorRepository.chartPreference("health_measurement_color", "")))
    val measurementColor = _measurementColor.asStateFlow()
    private val _fitColor = MutableStateFlow(com.abanana.abattery.data.health.HealthChartColors.normalize(
        monitorRepository.chartPreference("health_fit_color", "")))
    val fitColor = _fitColor.asStateFlow()
    fun setMeasurementColor(value: String?) = saveHealthColor("health_measurement_color", _measurementColor, value)
    fun setFitColor(value: String?) = saveHealthColor("health_fit_color", _fitColor, value)
    private fun saveHealthColor(key: String, state: MutableStateFlow<String?>, value: String?) {
        val color = com.abanana.abattery.data.health.HealthChartColors.normalize(value)
        require(value == null || color != null)
        state.value = color
        monitorRepository.saveChartPreference(key, color ?: "")
    }
    private val _healthDisplayDays = MutableStateFlow(monitorRepository.chartPreference("health_display_days", "90")
        .toIntOrNull()?.takeIf(com.abanana.abattery.data.health.HealthChartWindow::valid) ?: 90)
    val healthDisplayDays = _healthDisplayDays.asStateFlow()
    fun setHealthDisplayDays(days: Int) {
        require(com.abanana.abattery.data.health.HealthChartWindow.valid(days))
        _healthDisplayDays.value = days
        monitorRepository.saveChartPreference("health_display_days", days.toString())
    }
    private val _healthHistory = MutableStateFlow<List<HealthPoint>>(emptyList())
    val healthHistory = _healthHistory.asStateFlow()
    private val _permissions = MutableStateFlow(PermissionState())
    val permissions = _permissions.asStateFlow()
    private val _appPower = MutableStateFlow<List<DrainEstimator.AppPowerStat>>(emptyList())
    val appPower = _appPower.asStateFlow()
    private val _chartNow = MutableStateFlow(System.currentTimeMillis())
    val chartNow = _chartNow.asStateFlow()
    val monitorNow = chartNow.map { it / 10_000L * 10_000L }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), _chartNow.value)
    @Volatile private var foreground = false
    private val visibleOwners = mutableSetOf<Any>()

    data class PermissionState(val keepAlive: Boolean = false, val usage: Boolean = false)

    fun setForeground(owner: Any, active: Boolean) {
        synchronized(visibleOwners) {
            if (active) visibleOwners.add(owner) else visibleOwners.remove(owner)
            foreground = visibleOwners.isNotEmpty()
        }
        if (active) refreshPermissions()
    }

    fun refreshPermissions() {
        _permissions.value = PermissionState(isIgnoringBatteryOptimizations(), hasUsageAccess())
    }

    fun setCurrentRange(range: ChartRange) {
        _currentRange.value = range
        monitorRepository.saveChartPreference("current_range", range.name)
    }
    fun setTemperatureRange(range: ChartRange) {
        _temperatureRange.value = range
        monitorRepository.saveChartPreference("temperature_range", range.name)
    }
    fun setSmoothingDays(days: Int) {
        _smoothingDays.value = days.coerceIn(0, 30)
        healthEstimator.setFitWindow(_smoothingDays.value)
        monitorRepository.saveChartPreference("health_smoothing", _smoothingDays.value.toString())
    }

    val monitorState = monitorRepository.state

    val healthState = healthEstimator.state
    val settings = MonitorPreferences.observeSettings(context).stateIn(viewModelScope,
        SharingStarted.WhileSubscribed(5_000), MonitorPreferences.settings(context))

    private val _forecast = MutableStateFlow(DrainEstimator.Forecast())
    val forecast = _forecast.asStateFlow()

    private val _history = MutableStateFlow(HistoryState())
    val history = _history.asStateFlow()

    private val _hideNotification = MutableStateFlow(monitorRepository.hidePersistentNotification())
    val hideNotification = _hideNotification.asStateFlow()

    fun setHideNotification(hide: Boolean) {
        monitorRepository.setHidePersistentNotification(hide)
        _hideNotification.value = hide
    }

    fun notificationChannelSettingsIntent(): Intent =
        monitorRepository.notificationChannelSettingsIntent()

    private val currentBuffer = ArrayDeque<TimePoint>()
    private val temperatureBuffer = ArrayDeque<TimePoint>()

    init {
        healthEstimator.setFitWindow(_smoothingDays.value)
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                if (!foreground) { delay(500L); continue }
                try {
                    val info = RuntimeDiagnostics.measureSuspending("ui.live_read") { batteryDataSource.getBatteryInfo() }
                    RuntimeDiagnostics.measure("ui.live_publish") {
                    _batteryInfo.value = info
                    val now = System.currentTimeMillis()
                    _chartNow.value = now
                    currentBuffer.addLast(TimePoint(now, info.currentMicroA?.div(1000f), 3_000L))
                    temperatureBuffer.addLast(TimePoint(now, info.temperatureCelsius.takeIf { it.isFinite() && it in -40f..100f }, 3_000L))
                    while (currentBuffer.isNotEmpty() && currentBuffer.first().ts < now - 60_000L) currentBuffer.removeFirst()
                    while (temperatureBuffer.isNotEmpty() && temperatureBuffer.first().ts < now - 60_000L) temperatureBuffer.removeFirst()
                    liveCurrent.value = currentBuffer.toList()
                    liveTemperature.value = temperatureBuffer.toList()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    RuntimeDiagnostics.failure("ui.live_read", error)
                }
                delay(500L)
            }
        }
        loadHistory()
        // Load immediately when the detail screen subscribes, and cancel when
        // it leaves. Dashboard forecasting does not need a second attribution.
        viewModelScope.launch(Dispatchers.IO) {
            _appPower.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
                if (!visible) return@collectLatest
                while (isActive) {
                    try {
                        _appPower.value = drainEstimator.appPowerAttribution()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        RuntimeDiagnostics.failure("ui.app_attribution", error)
                    }
                    delay(FORECAST_REFRESH_MS)
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            var historyProfileId: String? = null
            combine(profiles.observeActiveProfile(), chartNow.map { it / 86_400_000L }.distinctUntilChanged(),
                healthDisplayDays, smoothingDays) { profile, _, days, fit ->
                profile.id to com.abanana.abattery.data.health.HealthChartWindow.queryStart(System.currentTimeMillis(), days, fit)
            }.distinctUntilChanged().flatMapLatest { (id, since) ->
                    if (historyProfileId != id) {
                        _healthHistory.value = emptyList()
                        historyProfileId = id
                    }
                    dao.observeHealthMeasurements(id, since, com.abanana.abattery.data.health.SessionQuality.VERSION)
                }.distinctUntilChanged()
                .collect { sessions ->
                _healthHistory.value = sessions.mapNotNull { row ->
                    val saved = row.session
                    val measurement = com.abanana.abattery.data.health.ChargeMeasurement.fromEvidence(row.measurementEvidence)
                        ?: return@mapNotNull null
                    val s = measurement.project(saved, saved.healthDesignMah)
                    val ts = s.endTs ?: return@mapNotNull null
                    val percent = s.healthPercent ?: return@mapNotNull null
                    val capacity = s.capacityEstMah ?: return@mapNotNull null
                    val design = s.healthDesignMah ?: return@mapNotNull null
                    HealthPoint(s.id, ts, percent, capacity, design, com.abanana.abattery.data.health.HealthSnapshot.weight(s), s.healthBackfilled == true)
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            profiles.observeActiveProfile().collectLatest {
                _forecast.value = DrainEstimator.Forecast()
                _appPower.value = emptyList()
                healthEstimator.refresh()
                _batteryInfo.value?.let { info -> _forecast.value = drainEstimator.forecast(info.percent, info.isCharging) }
                if (_appPower.subscriptionCount.value > 0) _appPower.value = drainEstimator.appPowerAttribution()
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            monitorRepository.refreshTodaySamples()
            while (isActive) {
                if (foreground) {
                    monitorRepository.refreshTodaySamples()
                    val (current, temperature) = monitorRepository.chartSeriesSince(System.currentTimeMillis() - 43_200_000L)
                    archiveCurrent.value = current
                    archiveTemperature.value = temperature
                }
                delay(10_000L)
            }
        }
        // Pick up estimates for sessions that closed while no UI was attached,
        // then start forecasting so the first tick sees the measured capacity.
        viewModelScope.launch(Dispatchers.IO) {
            healthEstimator.refresh()
            while (isActive) {
                if (!foreground) { delay(1_000L); continue }
                val info = _batteryInfo.value
                try {
                    if (info != null) {
                        _forecast.value = drainEstimator.forecast(info.percent, info.isCharging)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    RuntimeDiagnostics.failure("ui.forecast", error)
                }
                delay(if (info == null) 1_000L else FORECAST_REFRESH_MS)
            }
        }
    }

    private fun loadHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            combine(
                monitorRepository.observeRecentSessions(SessionEntity.TYPE_CHARGE, HISTORY_LIMIT),
                monitorRepository.observeRecentSessions(SessionEntity.TYPE_DISCHARGE, HISTORY_LIMIT),
            ) { charges, discharges -> charges to discharges }
                .collect { (charges, discharges) ->
                    val (chargeTotal, dischargeTotal) = monitorRepository.completedSessionCounts()
                    _history.value = HistoryState(
                        chargeSessions = charges,
                        dischargeSessions = discharges,
                        chargeTotal = chargeTotal,
                        dischargeTotal = dischargeTotal,
                    )
                }
        }
    }

    suspend fun sessionById(id: Long): SessionDetailData? {
        val session = monitorRepository.sessionById(id) ?: return null
        return SessionDetailData(
            session = session,
            detail = monitorRepository.sessionDetail(session),
            profile = profiles.profile(session.profileId),
            quality = healthEstimator.qualityForSession(session.id),
        )
    }

    fun startMonitor() = monitorRepository.startService()

    fun stopMonitor() = monitorRepository.stopService()

    fun isIgnoringBatteryOptimizations(): Boolean = monitorRepository.isIgnoringBatteryOptimizations()

    fun ignoreBatteryOptimizationsIntent(): Intent = monitorRepository.ignoreBatteryOptimizationsIntent()

    fun hasUsageAccess(): Boolean = monitorRepository.hasUsageAccess()

    fun usageAccessIntent(): Intent = monitorRepository.usageAccessIntent()

    private companion object {
        const val HISTORY_LIMIT = 20
        const val FORECAST_REFRESH_MS = 30_000L

        fun mergeSeries(archive: List<TimePoint>, live: List<TimePoint>): List<TimePoint> {
            val liveStart = live.firstOrNull()?.ts
            return (if (liveStart == null) archive else archive.filter { it.ts < liveStart }) + live
        }
    }
}
