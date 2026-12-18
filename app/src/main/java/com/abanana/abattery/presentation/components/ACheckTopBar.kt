// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.components

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import com.abanana.abattery.R
import com.abanana.abattery.presentation.locale.LanguagePickerDialog
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.UiSize
import com.abanana.abattery.ui.theme.UiSpacing
import com.abanana.abattery.ui.theme.UiLayout
import com.abanana.abattery.ui.theme.ThemeMode

@Composable
fun ACheckTopBar(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    var themeMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    var languageOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val c = AppTheme.colors
    val barTitle = stringResource(R.string.app_bar_title)
    val versionName = remember {
        try {
            val pm = context.packageManager
            val pkg = context.packageName
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)).versionName
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0).versionName
            }
        } catch (_: Exception) {
            "—"
        }
    }

    LanguagePickerDialog(visible = languageOpen, onDismiss = { languageOpen = false })

    if (aboutOpen) {
        AdaptiveDialog(
            onDismissRequest = { aboutOpen = false },
            title = {
                Text(
                    stringResource(R.string.app_name),
                    style = AppTextStyles.pageTitle,
                    color = c.primaryGreen,
                )
            },
            text = {
                Text(
                    stringResource(R.string.dialog_version, versionName ?: "—"),
                    color = c.onSurface,
                    style = AppTextStyles.body,
                )
            },
            confirmButton = {
                FineAction(stringResource(R.string.action_ok), { aboutOpen = false })
            },
        )
    }

    Box(
        modifier = Modifier
            // Scroll controls can extend their accessibility touch bounds above the viewport.
            .zIndex(UiLayout.fixedBarZIndex)
            .semantics { isTraversalGroup = true; traversalIndex = UiLayout.fixedBarTraversalIndex }
            .fillMaxWidth()
            .background(c.background)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .heightIn(min = UiSize.toolbar)
            .padding(horizontal = UiSpacing.inline),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .adaptiveContentWidth(adaptiveColumns())
                .padding(horizontal = UiSpacing.item),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.item),
            ) {
                Icon(
                    Icons.Filled.BatteryChargingFull,
                    contentDescription = null,
                    tint = c.primaryGreen,
                    modifier = Modifier.size(UiSize.icon),
                )
                Text(
                    barTitle,
                    modifier = Modifier.weight(1f, fill = false),
                    style = AppTextStyles.appTitle,
                    color = c.primaryGreen,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Box {
                    IconButton(
                        onClick = { themeMenuExpanded = true },
                        modifier = Modifier.size(UiSize.touchTarget),
                    ) {
                        Icon(
                            imageVector = themeModeIcon(themeMode),
                            contentDescription = stringResource(R.string.cd_theme_menu),
                            tint = c.outline,
                            modifier = Modifier.size(UiSize.icon),
                        )
                    }
                    DropdownMenu(
                        expanded = themeMenuExpanded,
                        onDismissRequest = { themeMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.theme_system),
                                )
                            },
                            onClick = {
                                themeMenuExpanded = false
                                onThemeModeChange(ThemeMode.SYSTEM)
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.theme_light),
                                )
                            },
                            onClick = {
                                themeMenuExpanded = false
                                onThemeModeChange(ThemeMode.LIGHT)
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.theme_dark),
                                )
                            },
                            onClick = {
                                themeMenuExpanded = false
                                onThemeModeChange(ThemeMode.DARK)
                            },
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(UiSize.touchTarget),
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = c.outline,
                            modifier = Modifier.size(UiSize.icon),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.menu_language),
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                languageOpen = true
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.menu_about),
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                aboutOpen = true
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun themeModeIcon(mode: ThemeMode): ImageVector = when (mode) {
    ThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
    ThemeMode.LIGHT -> Icons.Filled.LightMode
    ThemeMode.DARK -> Icons.Filled.DarkMode
}
