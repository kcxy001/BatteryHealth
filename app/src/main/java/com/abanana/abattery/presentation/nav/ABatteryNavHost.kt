package com.abanana.abattery.presentation.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.abanana.abattery.presentation.battery.BatteryLifeScreen
import com.abanana.abattery.presentation.battery.BatteryScreen
import com.abanana.abattery.presentation.history.HistoryScreen
import com.abanana.abattery.presentation.history.SessionDetailScreen
import com.abanana.abattery.presentation.settings.MonitorSettingsScreen
import com.abanana.abattery.presentation.settings.ProfilesScreen
import com.abanana.abattery.presentation.settings.EstimateExplanationScreen
import com.abanana.abattery.ui.theme.ThemeMode

object Routes {
    const val DASHBOARD = "dashboard"
    const val HISTORY = "history"
    const val BATTERY_LIFE = "battery_life"
    const val SESSION_DETAIL = "session/{sessionId}"
    const val MONITOR_SETTINGS = "monitor_settings"
    const val PROFILES = "profiles"
    const val EXPLANATION = "explanation"
    const val PROFILE_HISTORY = "history?profileId={profileId}"

    fun sessionDetail(sessionId: Long) = "session/$sessionId"
}

@Composable
fun ABatteryNavHost(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
    settingsLaunch: Int = 0,
) {
    val navController = rememberNavController()
    LaunchedEffect(settingsLaunch) { if (settingsLaunch > 0) navController.navigate(Routes.MONITOR_SETTINGS) { launchSingleTop = true } }
    NavHost(
        navController = navController,
        startDestination = Routes.DASHBOARD,
        modifier = modifier,
        enterTransition = { fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 18 } },
        exitTransition = { fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { -it / 18 } },
        popEnterTransition = { fadeIn(tween(180)) + slideInHorizontally(tween(220)) { -it / 18 } },
        popExitTransition = { fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { it / 18 } },
    ) {
        composable(Routes.DASHBOARD) {
            BatteryScreen(
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                onOpenHistory = { navController.navigate(Routes.HISTORY) },
                onOpenBatteryLife = { navController.navigate(Routes.BATTERY_LIFE) },
                onOpenSession = { sessionId -> navController.navigate(Routes.sessionDetail(sessionId)) },
                onOpenSettings = { navController.navigate(Routes.MONITOR_SETTINGS) },
                onOpenProfiles = { navController.navigate(Routes.PROFILES) },
                onOpenExplanation = { navController.navigate(Routes.EXPLANATION) },
            )
        }
        composable(Routes.BATTERY_LIFE) {
            BatteryLifeScreen(
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.MONITOR_SETTINGS) {
            MonitorSettingsScreen(onBack = { navController.popBackStack() }, onProfiles = { navController.navigate(Routes.PROFILES) })
        }
        composable(Routes.PROFILES) {
            ProfilesScreen(onBack = { navController.popBackStack() }, onHistory = { id -> navController.navigate("history?profileId=${android.net.Uri.encode(id)}") })
        }
        composable(Routes.EXPLANATION) { EstimateExplanationScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.PROFILE_HISTORY, arguments = listOf(navArgument("profileId") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
            HistoryScreen(
                onBack = { navController.popBackStack() },
                profileId = entry.arguments?.getString("profileId"),
            )
        }
        composable(
            route = Routes.SESSION_DETAIL,
            arguments = listOf(navArgument("sessionId") { type = NavType.LongType }),
        ) { entry ->
            val sessionId = entry.arguments?.getLong("sessionId") ?: return@composable
            SessionDetailScreen(
                sessionId = sessionId,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
