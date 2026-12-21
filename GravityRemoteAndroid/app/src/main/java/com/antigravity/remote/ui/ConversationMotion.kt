@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.antigravity.remote.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// A conversation can be visible in both a spotlight and a project group.
internal class CardAnchor(val conversationId: String)
internal class NavigationMotion {
    var pending: CardAnchor? = null
    var target: Pair<String, CardAnchor>? = null
    // NavHost disposes covered pages. Keep only the two most recent previews.
    val previews = linkedMapOf<String, ImageBitmap>()
}

private val LocalMotion = staticCompositionLocalOf<NavigationMotion?> { null }
private val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
private val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
private val LocalChatAnchor = staticCompositionLocalOf<CardAnchor?> { null }

@Composable
internal fun NavigationLayout(motion: NavigationMotion, content: @Composable () -> Unit) {
    SharedTransitionLayout {
        CompositionLocalProvider(
            LocalMotion provides motion,
            LocalSharedTransitionScope provides this,
            content = content
        )
    }
}

@Composable
internal fun <T> rememberCardOpen(anchor: CardAnchor, open: (T) -> Unit): (T) -> Unit {
    val motion = LocalMotion.current
    return {
        motion?.pending = anchor
        try {
            open(it)
        } finally {
            motion?.pending = null
        }
    }
}

@Composable
internal fun rememberCardClick(anchor: CardAnchor, open: () -> Unit): () -> Unit {
    val action = rememberCardOpen<Unit>(anchor) { open() }
    return { action(Unit) }
}

@Composable
internal fun Modifier.conversationBounds(anchor: CardAnchor? = LocalChatAnchor.current): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalNavAnimatedVisibilityScope.current ?: return this
    if (anchor == null) return this
    val radius = if (anchor === LocalChatAnchor.current) {
        val animated by visibility.transition.animateDp(
            transitionSpec = { tween(340) }, label = "Chat container corners"
        ) { if (it == EnterExitState.PreEnter) 20.dp else 0.dp }
        animated
    } else 20.dp
    return with(shared) {
        sharedBounds(
            sharedContentState = rememberSharedContentState(anchor),
            animatedVisibilityScope = visibility,
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(radius))
        )
    }
}

internal data class PageTransform(val scale: Float, val offsetFraction: Float, val radiusDp: Float)

internal fun pageTransform(progress: Float, edge: Int): PageTransform {
    val p = progress.coerceIn(0f, 1f)
    val direction = if (edge == BackEventCompat.EDGE_RIGHT) -1f else 1f
    return PageTransform(1f - 0.14f * p, direction * 0.055f * p, 28f * p)
}

@Composable
internal fun AnimatedVisibilityScope.NavigationPage(
    entry: NavBackStackEntry,
    controller: NavHostController,
    current: Boolean,
    main: Boolean = false,
    content: @Composable () -> Unit
) {
    val motion = checkNotNull(LocalMotion.current)
    val anchor = remember(entry) { motion.target?.takeIf { it.first == entry.id }?.second }
    val layer = rememberGraphicsLayer()
    val leaving = transition.targetState == EnterExitState.PostExit
    val dim by transition.animateFloat(
        transitionSpec = { tween(240) }, label = "Covered page scrim"
    ) { if (it == EnterExitState.PostExit && controller.previousBackStackEntry == entry) 0.14f else 0f }
    LaunchedEffect(leaving) {
        if (leaving && controller.previousBackStackEntry == entry && layer.size.width > 0) {
            motion.previews.remove(entry.id)
            motion.previews[entry.id] = layer.toImageBitmap()
            if (motion.previews.size > 2) motion.previews.remove(motion.previews.keys.first())
        }
    }
    val progress = remember { Animatable(0f) }
    var edge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var dy by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    // Register before the content so its own menus and dialogs have priority.
    PredictiveBackHandler(enabled = current && !main && !leaving) { events ->
        var startY: Float? = null
        try {
            events.collect { event ->
                if (startY == null) startY = event.touchY
                edge = event.swipeEdge
                dy = event.touchY - (startY ?: event.touchY)
                progress.snapTo(event.progress.coerceIn(0f, 1f))
            }
        } catch (cancel: CancellationException) {
            scope.launch { progress.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 550f)) }
            throw cancel
        }
        // Hold the final geometry through the host's fade, including on right-edge swipes.
        if (!controller.popBackStack()) progress.snapTo(0f)
    }
    val p = progress.value.coerceIn(0f, 1f)
    val pose = pageTransform(p, edge)
    val corners = RoundedCornerShape(pose.radiusDp.dp)
    Box(Modifier.fillMaxSize()) {
        if (p > 0f && current) {
            val preview = motion.previews[controller.previousBackStackEntry?.id]
            Box(Modifier.fillMaxSize().drawWithContent {
                if (preview != null) drawImage(preview, dstSize = androidx.compose.ui.unit.IntSize(
                    size.width.toInt(), size.height.toInt()
                ))
                drawRect(Color.Black.copy(alpha = 0.16f - 0.10f * p))
            })
        }
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    scaleX = pose.scale
                    scaleY = pose.scale
                    translationX = size.width * pose.offsetFraction
                    translationY = (dy * 0.18f).coerceIn(-size.height * 0.05f, size.height * 0.05f) * p
                    shape = corners
                    clip = p > 0f
                    shadowElevation = 10.dp.toPx() * p
                }
                .border(1.dp, Color.White.copy(alpha = 0.24f * p), corners)
                .drawWithContent {
                    if (leaving || p > 0f) drawContent() else {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    }
                    if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
                }
                // Leave the area outside an expanding shared Scaffold transparent.
                .background(if (anchor == null) LocalSurfaceTokens.current.canvasBackground else Color.Transparent)
        ) {
            CompositionLocalProvider(
                LocalNavAnimatedVisibilityScope provides this@NavigationPage,
                LocalChatAnchor provides anchor,
                content = content
            )
        }
    }
}
