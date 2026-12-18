package com.abanana.abattery.presentation.settings

import android.content.Context
import android.util.Log
import com.abanana.abattery.R
import com.abanana.abattery.data.monitor.MonitorPreferences

internal fun featureError(context: Context, error: Exception): String {
    Log.w("ABatteryFeatures", "Feature operation failed", error)
    val code = error.message.orEmpty()
    return when {
        code.startsWith("protected_data_limit:") -> context.getString(R.string.error_protected_limit, code.substringAfter(':'))
        code.startsWith("restore_capacity_required:") -> context.getString(R.string.backup_capacity_blocked,
            code.substringAfter(':'), MonitorPreferences.settings(context).logLimitMb.toString())
        code == "boundary_preview_changed" -> context.getString(R.string.error_boundary_changed)
        code == "invalid_boundary" -> context.getString(R.string.error_boundary_invalid)
        code == "unsupported_backup_version" -> context.getString(R.string.error_backup_version)
        code in setOf("backup_too_large", "backup_too_many_records", "backup_row_too_large") -> context.getString(R.string.error_backup_large)
        code in setOf("destination_unavailable", "backup_unavailable", "save_destination_required", "staging_unavailable") -> context.getString(R.string.error_file_unavailable)
        code.contains("backup") || code in setOf("invalid_manifest", "schema_missing") -> context.getString(R.string.error_backup_invalid)
        code in setOf("invalid_capacity", "invalid_log_limit") -> context.getString(R.string.setting_invalid)
        else -> context.getString(R.string.error_operation_failed)
    }
}
