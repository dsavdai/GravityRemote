package com.antigravity.remote

import android.content.Intent
import com.antigravity.remote.push.TaskAlertNotifier
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import com.antigravity.remote.island.LiveIslandNotificationBuilder
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.antigravity.remote.model.AppAppearanceMode
import com.antigravity.remote.ui.RootAppScreen
import com.antigravity.remote.ui.theme.AntigravityTheme

class MainActivity : ComponentActivity() {
    private val taskConversation = mutableStateOf<String?>(null)
    private fun readNotification(intent: Intent) {
        openIsland.value = intent.action == LiveIslandNotificationBuilder.OPEN
        taskConversation.value = if (intent.action == TaskAlertNotifier.OPEN)
            intent.getStringExtra(TaskAlertNotifier.ID)?.takeIf { it.isNotBlank() } else null
    }

    private val openIsland = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appState = (application as AntigravityRemoteApplication).appState
        intent?.data?.let { appState.importPairingUri(it) }
        if (savedInstanceState == null) readNotification(intent)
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

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> appState.handleForegroundChange(true)
                        Lifecycle.Event.ON_STOP -> {
                            if (!isChangingConfigurations) {
                                appState.handleForegroundChange(false)
                            }
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            LaunchedEffect(Unit) {
                appState.ensureBootstrapped()
            }

            AntigravityTheme(
                appearanceMode = prefs.appearanceMode,
                surfaceMaterial = prefs.surfaceMaterial,
                dynamicColor = prefs.dynamicColor
            ) {
                RootAppScreen(appState, openIsland.value, taskConversation.value) {
                    openIsland.value = false
                    taskConversation.value = null
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readNotification(intent)
        val appState = (application as AntigravityRemoteApplication).appState
        intent.data?.let { appState.importPairingUri(it) }
    }
}
