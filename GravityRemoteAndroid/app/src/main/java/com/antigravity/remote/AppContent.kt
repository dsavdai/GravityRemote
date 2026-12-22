package com.antigravity.remote

import androidx.compose.runtime.Composable
import android.content.res.Configuration
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowInsetsControllerCompat
import com.antigravity.remote.model.AppAppearanceMode
import com.antigravity.remote.ui.AppFrame
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.theme.AntigravityTheme

internal fun ComponentActivity.setAppContent(content: @Composable (AppState) -> Unit) {
    val appState = (application as AntigravityRemoteApplication).appState
    val sysNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val initialDark = when (appState.preferences.appearanceMode) {
        AppAppearanceMode.SYSTEM -> sysNight
        AppAppearanceMode.LIGHT -> false
        AppAppearanceMode.DARK -> true
    }
    // 仅在 onCreate 调用一次 enableEdgeToEdge，后续切换深浅模式仅更新系统栏图标明暗，避免重设 Decor flags 干扰 IME Insets
    enableEdgeToEdge(
        statusBarStyle = if (initialDark) SystemBarStyle.dark(Color.TRANSPARENT)
        else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        navigationBarStyle = if (initialDark) SystemBarStyle.dark(Color.TRANSPARENT)
        else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
    )

    setContent {
        val prefs = appState.preferences
        val systemDark = isSystemInDarkTheme()
        val isDark = when (prefs.appearanceMode) {
            AppAppearanceMode.SYSTEM -> systemDark
            AppAppearanceMode.LIGHT -> false
            AppAppearanceMode.DARK -> true
        }

        DisposableEffect(isDark) {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
            onDispose {}
        }

        LaunchedEffect(Unit) {
            appState.ensureBootstrapped()
        }

        AntigravityTheme(
            appearanceMode = prefs.appearanceMode,
            surfaceMaterial = prefs.surfaceMaterial,
            dynamicColor = prefs.dynamicColor
        ) {
            AppFrame(appState) { content(appState) }
        }
    }
}
