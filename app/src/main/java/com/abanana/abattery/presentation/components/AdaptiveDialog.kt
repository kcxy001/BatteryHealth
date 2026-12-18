package com.abanana.abattery.presentation.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.abanana.abattery.ui.theme.AppTextStyles
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.UiLayout
import com.abanana.abattery.ui.theme.UiShapes
import com.abanana.abattery.ui.theme.UiSpacing

/** The complete dialog can scroll when large title/actions leave too little body space. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptiveDialog(onDismissRequest: () -> Unit, title: @Composable () -> Unit,
    text: @Composable () -> Unit, confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null) {
    // Compose 1.6's custom-width measure replaces the window's IME height constraints.
    // Keep its parent measurement and size the window explicitly; the Surface owns the width cap.
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = true, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                // Compose 1.6 configures resize only below API 31.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } }
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
            .padding(horizontal = UiSpacing.page), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = UiLayout.dialogMaxWidth).fillMaxWidth()
                .pointerInput(Unit) { detectTapGestures {} }
                .heightIn(max = maxHeight * UiLayout.dialogMaxHeightFraction),
                shape = UiShapes.material.extraLarge, color = AppTheme.colors.surfaceLow) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(UiSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(UiSpacing.section)) {
                    ProvideTextStyle(AppTextStyles.pageTitle, title)
                    ProvideTextStyle(AppTextStyles.body, text)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                        verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}
