package com.abanana.abattery.presentation.settings

import com.abanana.abattery.domain.model.BatteryCapacityRules

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abanana.abattery.R
import com.abanana.abattery.data.db.BatteryProfileEntity
import com.abanana.abattery.data.profile.BoundaryPreview
import com.abanana.abattery.presentation.components.*
import com.abanana.abattery.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ProfilesScreen(onBack: () -> Unit, onHistory: (String) -> Unit,
    viewModel: FeatureViewModel = hiltViewModel(LocalContext.current as ComponentActivity)) {
    val c = AppTheme.colors
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val active by viewModel.activeProfile.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var replace by rememberSaveable { mutableStateOf(false) }
    var capacityId by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(c.background)) {
        FeatureTopBar(stringResource(R.string.battery_profiles), onBack, adaptive = true)
        AdaptivePage(Modifier.weight(1f)) {
            profiles.forEach { profile ->
                item("profile-${profile.id}") { SectionCard {
                    SectionLabel(profileName(profile))
                    Text(stringResource(if (active?.id == profile.id) R.string.profile_current else R.string.profile_archived), color = c.primaryGreen, style = AppTextStyles.body)
                    FeatureInfoRow(stringResource(R.string.profile_capacity), profile.designCapacityMah?.let { "$it mAh" } ?: stringResource(R.string.value_na))
                    FeatureInfoRow(stringResource(R.string.profile_capacity_source), capacitySource(profile.capacitySource))
                    if (profile.effectiveFromMs > 0) Text(formatTimestamp(profile.effectiveFromMs), color = c.onSurfaceVar, style = AppTextStyles.body)
                    profile.effectiveToMs?.let { Text("→ ${formatTimestamp(it)}", color = c.onSurfaceVar, style = AppTextStyles.body) }
                    if (profile.notes.isNotBlank()) Text(profile.notes, color = c.onSurfaceVar, style = AppTextStyles.body)
                    FineAction(stringResource(R.string.profile_edit_capacity), { capacityId = profile.id }, enabled = !busy)
                    FineAction(stringResource(R.string.profile_view_history), { onHistory(profile.id) })
                }
                }
            }
            item("replace") { SettingsSection {
                FineAction(stringResource(R.string.profile_replace), { replace = true }, enabled = !busy)
            }
            }
            message?.let { message -> item("feedback", fullSpan = true) { Text(message, color = c.onSurfaceVar, style = AppTextStyles.body) } }
        }
    }
    profiles.firstOrNull { it.id == capacityId }?.let { profile -> NumericDialog(stringResource(R.string.profile_capacity), profile.designCapacityMah ?: BatteryCapacityRules.MIN_MAH,
        BatteryCapacityRules.MAH_RANGE, supportingText = stringResource(R.string.profile_capacity_notice),
        onDismiss = { capacityId = null }, onSave = { capacityId = null; viewModel.capacity(profile.id, it) }) }
    if (replace) ReplaceDialog(viewModel, onDismiss = { replace = false })
}

@Composable
internal fun profileName(profile: BatteryProfileEntity): String =
    if (profile.id == "original") stringResource(R.string.profile_original) else profile.name

@Composable
internal fun capacitySource(source: String): String = stringResource(when (source) {
    "user" -> R.string.profile_source_user
    "system" -> R.string.profile_source_system
    "fallback" -> R.string.profile_source_fallback
    else -> R.string.profile_source_unknown
})

internal fun formatTimestamp(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

@Composable
private fun ReplaceDialog(viewModel: FeatureViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var capacity by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var atMs by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var editingTime by rememberSaveable { mutableStateOf(false) }
    var previewRequested by rememberSaveable { mutableStateOf(false) }
    var preview by remember { mutableStateOf<BoundaryPreview?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val valid = name.isNotBlank() && name.length <= 100 && capacity.toIntOrNull()?.let { it in BatteryCapacityRules.MAH_RANGE } == true && notes.length <= 2000
    LaunchedEffect(previewRequested) {
        if (previewRequested) {
            try { preview = viewModel.previewBoundary(atMs) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = featureError(context, e); previewRequested = false }
        } else preview = null
    }
    if (editingTime) {
        EffectiveTimeDialog(atMs, onDismiss = { editingTime = false }, onSave = { atMs = it; editingTime = false })
    } else if (preview != null) {
        val boundary = preview!!
        AdaptiveDialog(onDismissRequest = { previewRequested = false }, title = { Text(stringResource(R.string.profile_boundary_preview)) },
            text = {
                Text(formatTimestamp(boundary.effectiveFromMs))
                Text(stringResource(R.string.profile_boundary_counts, boundary.reassignedCount, boundary.crossingSessionIds.size))
                Text(stringResource(R.string.profile_replace_notice), style = AppTextStyles.body)
            }, confirmButton = {
                FineAction(stringResource(R.string.setting_cancel), { previewRequested = false })
                FineAction(stringResource(R.string.profile_replace_confirm), {
                    viewModel.replace(name, capacity.toInt(), atMs, notes, boundary); onDismiss()
                }, enabled = !busy)
            })
    } else {
        AdaptiveDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.profile_replace)) }, text = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.profile_name)) }, enabled = !previewRequested)
            OutlinedTextField(capacity, { capacity = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.profile_capacity)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = !previewRequested)
            Text(stringResource(R.string.profile_effective), style = AppTextStyles.body)
            FineAction(formatTimestamp(atMs), { editingTime = true }, enabled = !previewRequested)
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.profile_notes)) }, enabled = !previewRequested)
            Text(stringResource(R.string.profile_replace_notice), style = AppTextStyles.body)
            if (previewRequested) Text(stringResource(R.string.feature_working), style = AppTextStyles.supporting)
            error?.let { Text(it, color = AppTheme.colors.secondary, style = AppTextStyles.body) }
        }, confirmButton = {
            FineAction(stringResource(R.string.setting_cancel), onDismiss)
            FineAction(stringResource(R.string.profile_preview_boundary), { error = null; previewRequested = true }, enabled = valid && !previewRequested && !busy)
        })
    }
}

@Composable
private fun EffectiveTimeDialog(atMs: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    val initial = remember(atMs) { Instant.ofEpochMilli(atMs).atZone(ZoneId.systemDefault()) }
    var date by rememberSaveable { mutableStateOf(initial.toLocalDate().toString()) }
    var time by rememberSaveable { mutableStateOf(initial.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    val parsed = runCatching {
        java.time.LocalDateTime.of(java.time.LocalDate.parse(date), java.time.LocalTime.parse(time))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
    AdaptiveDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.profile_effective)) }, text = {
        OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.profile_effective_date)) }, isError = parsed == null)
        OutlinedTextField(time, { time = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.profile_effective_time)) }, isError = parsed == null)
    }, confirmButton = {
        FineAction(stringResource(R.string.setting_cancel), onDismiss)
        FineAction(stringResource(R.string.setting_save), { parsed?.let(onSave) }, enabled = parsed != null)
    })
}
