package com.antigravity.remote.ui.components

import android.os.Build
import android.view.Window
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class BackMotion {
    val progress = Animatable(0f)
    var direction by mutableFloatStateOf(1f)

    fun transform(fullscreen: Boolean) = Modifier.graphicsLayer {
        val p = progress.value
        scaleX = 1f - 0.1f * p
        scaleY = scaleX
        translationX = direction * size.width * 0.04f * p
        if (fullscreen) {
            clip = p > 0f
            shape = RoundedCornerShape(28.dp * p)
        } else {
            alpha = 1f - 0.55f * p
        }
    }
}

@Composable
private fun rememberBackMotion(enabled: Boolean, onBack: () -> Unit): BackMotion {
    val motion = remember(enabled) { BackMotion() }
    val scope = rememberCoroutineScope()
    val commit by rememberUpdatedState(onBack)
    if (enabled) {
        PredictiveBackHandler(enabled = true) { events ->
            try {
                events.collect { event ->
                    motion.direction = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                    motion.progress.snapTo(event.progress.coerceIn(0f, 1f))
                }
            } catch (cancel: CancellationException) {
                // The gesture coroutine is cancelled. The composable still owns the return animation.
                scope.launch { motion.progress.animateTo(0f, tween(180)) }
                throw cancel
            }
            commit()
            // A folder or subagent may have popped while the same dialog remains mounted.
            motion.progress.snapTo(0f)
        }
    }
    return motion
}

@Composable
internal fun predictiveBackOverlay(enabled: Boolean, onBack: () -> Unit): Modifier =
    rememberBackMotion(enabled, onBack).transform(fullscreen = false)

@Suppress("DEPRECATION") // Older releases need explicit transparent system bar colors.
private fun Window.configurePreviewBars(darkBackground: Boolean) {
    setDimAmount(0f)
    if (Build.VERSION.SDK_INT < 35) {
        statusBarColor = android.graphics.Color.TRANSPARENT
        navigationBarColor = android.graphics.Color.TRANSPARENT
    }
    WindowCompat.getInsetsController(this, decorView).apply {
        isAppearanceLightStatusBars = !darkBackground
        isAppearanceLightNavigationBars = !darkBackground
    }
}

@Composable
internal fun PredictiveBackFullscreenDialog(
    onDismissRequest: () -> Unit,
    darkBackground: Boolean = LocalSurfaceTokens.current.isDark,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        SideEffect { window.configurePreviewBars(darkBackground) }
        val motion = rememberBackMotion(enabled = true, onBack = onDismissRequest)
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = 1f - motion.progress.value }
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
            )
            Box(Modifier.fillMaxSize().then(motion.transform(fullscreen = true))) { content() }
        }
    }
}
