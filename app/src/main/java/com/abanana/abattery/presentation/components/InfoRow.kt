// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.UiSize

@Composable
fun InfoRow(
    label: String,
    value: String,
    valueColor: Color? = null,
    valueMaxLines: Int = Int.MAX_VALUE,
) {
    val c = AppTheme.colors
    Column {
        ValueRow(label, value, valueColor = valueColor ?: c.onSurface, valueMaxLines = valueMaxLines)
        HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.15f), thickness = UiSize.divider)
    }
}
