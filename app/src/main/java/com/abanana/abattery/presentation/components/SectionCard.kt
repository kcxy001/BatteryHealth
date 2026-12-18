// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.UiShapes
import com.abanana.abattery.ui.theme.UiSpacing

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    color: Color? = null,
    contentPadding: PaddingValues = UiSpacing.cardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bg = color ?: AppTheme.colors.surfaceLow
    Surface(
        modifier = modifier
            .fillMaxWidth(),
        shape = UiShapes.card,
        color = bg,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}
