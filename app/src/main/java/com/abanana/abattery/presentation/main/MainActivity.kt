// Modified from ABattery (https://github.com/abanana84/abattery); see NOTICE and LICENSE.
package com.abanana.abattery.presentation.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.abanana.abattery.presentation.nav.ABatteryNavHost
import com.abanana.abattery.presentation.components.AdaptiveWindowProvider
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.service.BatteryCollectionService
import com.abanana.abattery.ui.theme.ABatteryTheme
import com.abanana.abattery.ui.theme.AppTheme
import com.abanana.abattery.ui.theme.ThemeMode
import com.abanana.abattery.ui.theme.rememberThemeDark
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private var settingsLaunch by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_OPEN_MONITOR_SETTINGS, false)) settingsLaunch++
        if (MonitorPreferences.enabled(this)) {
            ContextCompat.startForegroundService(this, Intent(this, BatteryCollectionService::class.java))
        }
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        setContent {
            // collectAsStateWithLifecycle() needs this; some AppCompat + Compose stacks omit the default.
            CompositionLocalProvider(LocalLifecycleOwner provides this@MainActivity) {
                var themeMode by remember {
                    mutableStateOf(ThemeMode.fromOrdinal(prefs.getInt(KEY_THEME_MODE, ThemeMode.SYSTEM.ordinal)))
                }
                val darkTheme = rememberThemeDark(themeMode)
                val activity = LocalContext.current as AppCompatActivity

                SideEffect {
                    val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }

                val onThemeModeChange: (ThemeMode) -> Unit = { mode ->
                    themeMode = mode
                    prefs.edit().putInt(KEY_THEME_MODE, mode.ordinal).apply()
                }

                ABatteryTheme(darkTheme = darkTheme) {
                    Scaffold(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(AppTheme.colors.background),
                        containerColor = AppTheme.colors.background,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    ) { contentPadding ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(contentPadding)
                                .background(AppTheme.colors.background),
                        ) {
                            AdaptiveWindowProvider {
                                ABatteryNavHost(
                                themeMode = themeMode,
                                onThemeModeChange = onThemeModeChange,
                                settingsLaunch = settingsLaunch,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_MONITOR_SETTINGS, false)) settingsLaunch++
    }

    companion object {
        const val EXTRA_OPEN_MONITOR_SETTINGS = "open_monitor_settings"
        const val PREFS_NAME = "abattery_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val REQUEST_POST_NOTIFICATIONS = 100
    }
}
