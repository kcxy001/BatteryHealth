// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.AppTextStyles

@Composable
fun SectionLabel(text: String, color: Color? = null) {
    Text(
        text = text.uppercase(),
        style = AppTextStyles.section,
        color = color ?: AppTheme.colors.onSurfaceVar,
    )
}
