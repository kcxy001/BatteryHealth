package com.abanana.abattery.presentation.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abanana.abattery.R
import com.abanana.abattery.data.db.BatteryProfileEntity
import com.abanana.abattery.data.health.HealthEstimator
import com.abanana.abattery.data.monitor.BatteryMonitorRepository
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.data.monitor.MonitorSettings
import com.abanana.abattery.data.profile.BoundaryPreview
import com.abanana.abattery.data.profile.ProfileRepository
import com.abanana.abattery.data.storage.StorageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@HiltViewModel
class FeatureViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val profilesRepository: ProfileRepository,
    private val monitor: BatteryMonitorRepository,
    private val health: HealthEstimator,
    private val storageRepository: StorageRepository,
    private val collectionQualityRepository: com.abanana.abattery.data.diagnostics.CollectionQualityRepository,
    private val samplingDiagnostics: com.abanana.abattery.data.diagnostics.SamplingDiagnostics,
) : ViewModel() {
    val collectionQuality = collectionQualityRepository.state
    val collectionEnabled = MonitorPreferences.observeEnabled(context).stateIn(viewModelScope,
        SharingStarted.WhileSubscribed(5000), MonitorPreferences.enabled(context))
    val currentDiagnostics = MutableStateFlow(samplingDiagnostics.snapshot(System.currentTimeMillis()))
    fun refreshCollectionQuality() { viewModelScope.launch(Dispatchers.IO) {
        collectionQualityRepository.refresh()
        currentDiagnostics.value = samplingDiagnostics.snapshot(System.currentTimeMillis())
    } }
    val settings = MonitorPreferences.observeSettings(context).stateIn(viewModelScope,
        SharingStarted.WhileSubscribed(5000), MonitorPreferences.settings(context))
    val profiles = profilesRepository.observeProfiles().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activeProfile = profilesRepository.observeActiveProfile().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val storage = storageRepository.state
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    init { viewModelScope.launch(Dispatchers.IO) { profilesRepository.activeProfile(); storageRepository.refresh() } }
    fun refreshStorage() { viewModelScope.launch(Dispatchers.IO) { storageRepository.refresh() } }
    fun save(settings: MonitorSettings) = perform {
        val old = MonitorPreferences.settings(context)
        if (old.logLimitMb != settings.logLimitMb) storageRepository.validateLimitMb(settings.logLimitMb)
        MonitorPreferences.saveSettings(context, settings)
        if (old.logLimitMb != settings.logLimitMb) storageRepository.maintain(force = true)
        else storageRepository.refresh()
    }
    fun capacity(profileId: String, capacity: Int) = perform {
        profilesRepository.updateCapacity(profileId, capacity)
        health.refresh()
    }
    suspend fun previewBoundary(atMs: Long): BoundaryPreview = withContext(Dispatchers.IO) { profilesRepository.previewBoundary(atMs) }
    fun replace(name: String, capacity: Int, atMs: Long, notes: String, preview: BoundaryPreview) = perform {
        monitor.replaceBattery(name, capacity, atMs, notes, preview)
        health.refresh()
    }
    private fun perform(action: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try { action(); message.value = context.getString(R.string.feature_done) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { message.value = featureError(context, error) }
            finally { busy.value = false }
        }
    }
}
