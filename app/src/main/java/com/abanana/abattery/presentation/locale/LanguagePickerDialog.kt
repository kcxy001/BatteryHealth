// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.locale

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.abanana.abattery.R
import com.abanana.abattery.presentation.components.FineAction
import com.abanana.abattery.presentation.components.AdaptiveDialog
import java.util.Locale
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.UiSpacing
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.UiLayout
import com.abanana.abattery.ui.theme.UiSize

@Composable
fun LanguagePickerDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    val c = AppTheme.colors
    val listHeight = minOf(UiLayout.dialogListMaxHeight,
        LocalConfiguration.current.screenHeightDp.dp * UiLayout.dialogListHeightFraction)
    val scroll = rememberScrollState()
    val rawTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val followingSystem = rawTags.isBlank()
    val selectedTag = if (rawTags.isBlank()) {
        null
    } else {
        rawTags.split(",").firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun matchesSavedTag(tag: String): Boolean {
        if (followingSystem || selectedTag == null) return false
        val primary = selectedTag
        if (primary.equals(tag, ignoreCase = true)) return true
        val lp = Locale.forLanguageTag(primary)
        val lt = Locale.forLanguageTag(tag)
        return lp.language.equals(lt.language, ignoreCase = true)
    }

    AdaptiveDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.language_title),
                style = AppTextStyles.pageTitle,
                color = c.onSurface,
            )
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = listHeight)
                    .verticalScroll(scroll)
                    .selectableGroup(),
            ) {
                val systemSelected = followingSystem
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = systemSelected,
                            onClick = {
                                AppCompatDelegate.setApplicationLocales(
                                    LocaleListCompat.getEmptyLocaleList(),
                                )
                                onDismiss()
                            },
                            role = Role.RadioButton,
                        )
                        .heightIn(min = UiSize.touchTarget)
                        .padding(vertical = UiSpacing.row),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = systemSelected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = c.primaryGreen),
                    )
                    Text(
                        text = stringResource(R.string.language_follow_system),
                        color = c.onSurface,
                        modifier = Modifier.padding(start = UiSpacing.item),
                    )
                }
                Spacer(Modifier.height(UiSpacing.inline))
                SupportedAppLocales.tagsInOrder.forEach { tag ->
                    val selected = !followingSystem && matchesSavedTag(tag)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                onClick = {
                                    AppCompatDelegate.setApplicationLocales(
                                        LocaleListCompat.forLanguageTags(tag),
                                    )
                                    onDismiss()
                                },
                            role = Role.RadioButton,
                        )
                            .heightIn(min = UiSize.touchTarget)
                            .padding(vertical = UiSpacing.row),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = c.primaryGreen),
                        )
                        Text(
                            text = SupportedAppLocales.nativeDisplayName(tag),
                            color = c.onSurface,
                            modifier = Modifier.padding(start = UiSpacing.item),
                        )
                    }
                }
            }
        },
        confirmButton = {
            FineAction(stringResource(R.string.action_close), onDismiss)
        },
    )
}
