// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Device fonts avoid dependence on a downloadable font provider at startup.
object AppTextStyles {
    val body = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 20.sp)
    val value = body.copy(fontWeight = FontWeight.Medium)
    val action = value
    val supporting = body.copy(fontSize = 11.sp, lineHeight = 16.sp)
    val section = body.copy(fontSize = 10.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp)
    val chartLabel = body.copy(fontSize = 10.sp, lineHeight = 14.sp)
    val cardTitle = body.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
    val pageTitle = body.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
    val appTitle = body.copy(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
    val metric = pageTitle
    val hero = body.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold)
}

val AppMaterialTypography = Typography(
    displayLarge = AppTextStyles.hero,
    displayMedium = AppTextStyles.hero,
    displaySmall = AppTextStyles.hero,
    headlineLarge = AppTextStyles.hero,
    headlineMedium = AppTextStyles.pageTitle,
    headlineSmall = AppTextStyles.pageTitle,
    titleLarge = AppTextStyles.pageTitle,
    titleMedium = AppTextStyles.cardTitle,
    titleSmall = AppTextStyles.value,
    bodyLarge = AppTextStyles.body,
    bodyMedium = AppTextStyles.body,
    bodySmall = AppTextStyles.supporting,
    labelLarge = AppTextStyles.action,
    labelMedium = AppTextStyles.supporting,
    labelSmall = AppTextStyles.chartLabel,
)
