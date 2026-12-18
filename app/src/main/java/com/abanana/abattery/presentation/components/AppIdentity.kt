package com.abanana.abattery.presentation.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.abanana.abattery.ui.theme.*

@Composable
fun rememberAppIcon(packageName: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(packageName, context) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val pixels = UiSize.appIconBitmapPixels
            val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, pixels, pixels)
            drawable.draw(Canvas(bitmap))
            bitmap.asImageBitmap()
        }.getOrNull()
    }
}

@Composable
fun AppIdentityRow(packageName: String, trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit) {
    val icon = rememberAppIcon(packageName)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UiSpacing.section)) {
        if (icon == null) Spacer(Modifier.size(UiSize.appIcon))
        else Image(icon, null, Modifier.size(UiSize.appIcon).clip(UiShapes.material.small))
        BoxWithConstraints(Modifier.weight(1f)) {
            val trailingMaxWidth = maxWidth / 2
            when {
                trailing == null -> Column(Modifier.fillMaxWidth(), content = content)
                maxWidth / fontScale >= UiLayout.appIdentityWithTrailingMinWidth -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(UiSpacing.section)) {
                        Column(Modifier.weight(1f), content = content)
                        Box(Modifier.widthIn(max = trailingMaxWidth)) { trailing() }
                    }
                }
                else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UiSpacing.inline)) {
                    Column(Modifier.fillMaxWidth(), content = content)
                    Box(Modifier.align(Alignment.End)) { trailing() }
                }
            }
        }
    }
}
