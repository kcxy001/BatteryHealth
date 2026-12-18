package com.abanana.abattery.presentation.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abanana.abattery.R
import com.abanana.abattery.data.backup.BackupPreview
import com.abanana.abattery.data.backup.BackupRepository
import com.abanana.abattery.data.health.HealthEstimator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

@HiltViewModel
class BackupViewModel @Inject constructor(@ApplicationContext private val context: Context,
    private val repository: BackupRepository, private val health: HealthEstimator) : ViewModel() {
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val preview = MutableStateFlow<BackupPreview?>(null)
    var selectedUri: Uri? = null
        private set
    fun create(uri: Uri? = null) = work {
        val result = repository.createBackup(uri)
        message.value = context.getString(R.string.backup_saved, result.filename, result.location)
    }
    fun inspect(uri: Uri) = work {
        selectedUri = uri
        preview.value = repository.inspectBackup(uri)
    }
    fun dismiss() { preview.value = null; selectedUri = null }
    fun restore(settings: Boolean) = work {
        val uri = selectedUri ?: return@work
        val result = repository.restoreBackup(uri, settings, confirmedRetention = true)
        preview.value = null; selectedUri = null
        health.refresh()
        message.value = context.getString(R.string.backup_merged, result.added, result.duplicates, result.skipped)
    }
    private fun work(operation: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true; message.value = null
        viewModelScope.launch(Dispatchers.IO) {
            try { operation() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { message.value = featureError(context, error) }
            finally { busy.value = false }
        }
    }
}
