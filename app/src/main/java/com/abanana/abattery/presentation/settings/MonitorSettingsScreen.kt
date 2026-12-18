package com.abanana.abattery.presentation.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abanana.abattery.R
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.data.monitor.MonitorSettings
import com.abanana.abattery.presentation.components.*
import com.abanana.abattery.service.BatteryAlertController
import com.abanana.abattery.ui.theme.AppTheme
import kotlinx.coroutines.delay

@Composable
fun MonitorSettingsScreen(
    onBack: () -> Unit,
    onProfiles: () -> Unit,
    viewModel: FeatureViewModel = hiltViewModel(LocalContext.current as ComponentActivity),
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val quality by viewModel.collectionQuality.collectAsStateWithLifecycle()
    val diagnostics by viewModel.currentDiagnostics.collectAsStateWithLifecycle()
    val collectionEnabled by viewModel.collectionEnabled.collectAsStateWithLifecycle()
    var shrinking by rememberSaveable(stateSaver = pendingSettingsSaver) { mutableStateOf<MonitorSettings?>(null) }
    var notifications by remember { mutableStateOf(BatteryAlertController.notificationsAvailable(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifications = BatteryAlertController.notificationsAvailable(context)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifications = BatteryAlertController.notificationsAvailable(context)
                viewModel.refreshStorage()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        viewModel.refreshCollectionQuality()
        while (true) {
            viewModel.refreshStorage()
            delay(5000)
        }
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { viewModel.refreshCollectionQuality(); delay(60_000) }
        }
    }
    fun save(next: MonitorSettings) {
        if (next.logLimitMb < settings.logLimitMb) shrinking = next else viewModel.save(next)
    }
    fun enable(next: MonitorSettings) {
        viewModel.save(next)
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Column(Modifier.fillMaxSize().background(AppTheme.colors.background)) {
        FeatureTopBar(stringResource(R.string.monitor_settings), onBack, adaptive = true)
        AdaptivePage(Modifier.weight(1f)) {
            item("sampling") {
                SamplingSettingsCard(settings, storage.usedBytes, busy, ::save)
            }
            item("alerts") {
                BatteryAlertsCard(
                    settings, busy, notifications,
                    collectionEnabled = MonitorPreferences.enabled(context),
                    onSave = ::save,
                    onEnable = ::enable,
                    onNotificationSettings = { context.startActivity(BatteryAlertController.channelSettingsIntent(context)) },
                )
            }
            item("collection-quality") {
                SamplingQualityCard(quality, diagnostics, collectionEnabled, settings, MonitorPreferences.settingsChangedAt(context))
            }
            item("profiles") { BatteryProfilesCard(onProfiles) }
            item("backup") { BackupSection() }
            if (busy || message != null) item("feedback", fullSpan = true) {
                SettingsSection { SettingsFeedback(busy, message) }
            }
        }
    }
    shrinking?.let { pending ->
        AdaptiveDialog(
            onDismissRequest = { shrinking = null },
            title = { Text(stringResource(R.string.log_data_size)) },
            text = { Text(stringResource(R.string.log_shrink_notice)) },
            confirmButton = { FineAction(stringResource(R.string.setting_save), { shrinking = null; viewModel.save(pending) }) },
            dismissButton = { FineAction(stringResource(R.string.setting_cancel), { shrinking = null }) },
        )
    }
}

private val pendingSettingsSaver = Saver<MonitorSettings?, List<Any>>(
    save = {
        it?.run {
            listOf(chargeIntervalSec, screenOnIntervalSec, screenOffIntervalSec, logLimitMb,
                chargeAlertEnabled, chargeAlertPercent, temperatureAlertEnabled, lowTemperatureC, highTemperatureC)
        } ?: emptyList()
    },
    restore = {
        if (it.isEmpty()) null else MonitorSettings(
            it[0] as Int, it[1] as Int, it[2] as Int, it[3] as Int,
            it[4] as Boolean, it[5] as Int, it[6] as Boolean, it[7] as Int, it[8] as Int,
        )
    },
)
