package com.abanana.abattery.presentation.settings

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abanana.abattery.R
import com.abanana.abattery.data.backup.BackupPreview
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.presentation.components.*
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.UiSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun BackupSection(viewModel: BackupViewModel = hiltViewModel(LocalContext.current as ComponentActivity)) {
    val context = LocalContext.current
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    var restoreSettings by rememberSaveable { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            restoreSettings = false
            viewModel.inspect(uri)
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.create(uri)
    }
    SettingsSection(stringResource(R.string.backup_data)) {
        SettingsActions {
            FineAction(stringResource(R.string.backup_create), {
                if (Build.VERSION.SDK_INT >= 29) viewModel.create()
                else create.launch("ABattery-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.zip")
            }, enabled = !busy)
            FineAction(stringResource(R.string.backup_restore), {
                open.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
            }, enabled = !busy)
        }
        if (busy || message != null) Spacer(Modifier.height(UiSpacing.item))
        SettingsFeedback(busy, message)
    }
    preview?.let { inspection ->
        BackupRestoreDialog(
            inspection = inspection,
            restoreSettings = restoreSettings,
            busy = busy,
            availableLimitMb = MonitorPreferences.settings(context).logLimitMb,
            onRestoreSettings = { restoreSettings = it },
            onDismiss = viewModel::dismiss,
            onRestore = { viewModel.restore(restoreSettings) },
        )
    }
}

@Composable
private fun BackupRestoreDialog(
    inspection: BackupPreview,
    restoreSettings: Boolean,
    busy: Boolean,
    availableLimitMb: Int,
    onRestoreSettings: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
) {
    val c = AppTheme.colors
    AdaptiveDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_restore), style = AppTextStyles.pageTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.item)) {
                Text(stringResource(R.string.backup_merge_notice), style = AppTextStyles.body, color = c.onSurface)
                SwitchRow(stringResource(R.string.backup_restore_settings), restoreSettings, onRestoreSettings, enabled = !busy)
                if (restoreSettings) Text(stringResource(R.string.backup_settings_notice), style = AppTextStyles.body, color = c.onSurface)
                if (inspection.expiringSessions > 0 || inspection.expiringRawSamples > 0) Text(
                    stringResource(R.string.backup_retention_notice, inspection.expiringSessions, inspection.expiringRawSamples),
                    style = AppTextStyles.body, color = c.secondary,
                )
                if (inspection.requiresCapacity) Text(
                    stringResource(R.string.backup_capacity_blocked, inspection.requiredLimitMb.toString(), availableLimitMb.toString()),
                    style = AppTextStyles.body, color = c.secondary,
                )
            }
        },
        confirmButton = { FineAction(stringResource(R.string.backup_restore_confirm), onRestore, enabled = !busy && !inspection.requiresCapacity) },
        dismissButton = { FineAction(stringResource(R.string.setting_cancel), onDismiss, enabled = !busy) },
    )
}
