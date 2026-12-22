package com.antigravity.remote.ui

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.antigravity.remote.ui.theme.ExpressiveMotion
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import java.io.Serializable
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal sealed interface AppRoute : Serializable {
    data object Main : AppRoute
    data object Running : AppRoute
    data class NewChat(val projectId: String?) : AppRoute
    data class ProjectDetail(val projectId: String) : AppRoute
    data class Chat(val conversationId: String) : AppRoute
}

internal data class PageEntry(val route: AppRoute, val entryId: String = UUID.randomUUID().toString()) : Serializable

internal class PageStack(initial: List<PageEntry> = listOf(PageEntry(AppRoute.Main))) {
    var entries by mutableStateOf(initial)
        private set
    val top get() = entries.last()
    var entering: String? = null
        private set

    private fun append(base: List<PageEntry>, route: AppRoute) {
        require(route != AppRoute.Main)
        val entry = PageEntry(route)
        entering = entry.entryId
        entries = base + entry
    }

    fun push(route: AppRoute) = append(entries, route)
    fun replaceTop(route: AppRoute) = append(entries.dropLast(1).ifEmpty { entries }, route)
    fun resetTo(route: AppRoute) = append(entries.take(1), route)
    fun pop() {
        entering = null
        if (entries.size > 1) entries = entries.dropLast(1)
    }
}

internal data class BackFrame(
    val scale: Float, val radiusDp: Float, val elevationDp: Float, val xFraction: Float,
    val alpha: Float, val underScale: Float, val scrim: Float
)

internal fun backFrame(progress: Float, rightEdge: Boolean, finish: Float = 0f): BackFrame {
    val p = progress.coerceIn(0f, 1f)
    val remaining = 1f - finish
    val reveal = p * remaining + finish
    val direction = if (rightEdge) -1f else 1f
    return BackFrame(
        (1f - 0.12f * p) * remaining + 0.82f * finish,
        28f * reveal, 16f * reveal, direction * (0.10f * p * remaining + finish),
        remaining, 0.94f + 0.06f * reveal, 0.28f * (1f - reveal)
    )
}

private enum class Exit { Button, Gesture }

private class PageMotion(entering: Boolean) {
    val enter = Animatable(if (entering) 0f else 1f)
    val progress = Animatable(0f)
    val finish = Animatable(0f)
    var rightEdge by mutableStateOf(false)
    var deltaY by mutableFloatStateOf(0f)
    var exit by mutableStateOf<Exit?>(null)
    val predictive get() = progress.value > 0f || exit == Exit.Gesture
    val frame get() = backFrame(progress.value, rightEdge, finish.value)
    val slide get() = enter.value.coerceIn(0f, 1f)

    fun layer(front: Boolean) = Modifier.graphicsLayer {
        if (predictive) {
            val f = frame
            scaleX = if (front) f.scale else f.underScale
            scaleY = scaleX
            if (front) {
                translationX = size.width * f.xFraction
                val limit = 20.dp.toPx()
                translationY = deltaY.coerceIn(-limit, limit) * progress.value * f.alpha
                shape = RoundedCornerShape(f.radiusDp.dp)
                clip = progress.value > 0.001f || finish.value > 0.001f
                shadowElevation = f.elevationDp.dp.toPx()
                alpha = f.alpha
            }
        } else {
            translationX = size.width * (if (front) 1f - slide else -0.22f * slide)
        }
    }
}

@Composable
internal fun rememberPageStack() = rememberSaveable(
    saver = listSaver<PageStack, PageEntry>(save = { it.entries }, restore = { PageStack(it) })
) { PageStack() }

@Composable
internal fun PredictiveBackStack(
    stack: PageStack,
    content: @Composable (PageEntry, Boolean, () -> Unit) -> Unit
) {
    val holder = rememberSaveableStateHolder()
    val entries = stack.entries
    val top = entries.last()
    val motion = remember(top) { PageMotion(stack.entering == top.entryId) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val owner = checkNotNull(LocalOnBackPressedDispatcherOwner.current)
    // A covered page may still have a search field or a menu with its own callback.
    val inactive = remember(owner) {
        object : OnBackPressedDispatcherOwner {
            override val lifecycle get() = owner.lifecycle
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
    }
    DisposableEffect(entries) {
        onDispose {
            entries.filterNot { it in stack.entries }.forEach { holder.removeState(it.entryId) }
        }
    }
    LaunchedEffect(top, motion.exit) {
        focus.clearFocus(force = true)
        when (motion.exit) {
            null -> {
                motion.enter.animateTo(1f, ExpressiveMotion.spatial())
                return@LaunchedEffect
            }
            Exit.Button -> motion.enter.animateTo(0f, ExpressiveMotion.spatial())
            Exit.Gesture -> motion.finish.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
        }
        if (stack.top == top) stack.pop()
    }

    // Register before all page callbacks so the innermost active overlay gets first refusal.
    PredictiveBackHandler(enabled = entries.size > 1 && motion.exit == null) { events ->
        var startY: Float? = null
        try {
            events.collect { event ->
                if (startY == null) startY = event.touchY
                motion.deltaY = event.touchY - checkNotNull(startY)
                motion.rightEdge = event.swipeEdge == BackEventCompat.EDGE_RIGHT
                motion.progress.snapTo(event.progress.coerceIn(0f, 1f))
            }
        } catch (cancel: CancellationException) {
            scope.launch {
                motion.progress.animateTo(0f, spring(
                    stiffness = Spring.StiffnessMediumLow,
                    dampingRatio = Spring.DampingRatioNoBouncy
                ))
            }
            throw cancel
        }
        if (motion.exit == null) motion.exit = Exit.Gesture
    }

    entries.takeLast(2).forEach { entry ->
        key(entry.entryId) {
            val front = entry == top
            val isolation = if (front) Modifier.testTag("foregroundPage") else Modifier
                .semantics { hideFromAccessibility() }
                .focusProperties { onEnter = { cancelFocusChange() } }
                .focusGroup()
                .drawWithContent {
                    drawContent()
                    drawRect(Color.Black, alpha = if (motion.predictive) motion.frame.scrim else 0.16f * motion.slide)
                }
            Box(
                Modifier.fillMaxSize()
                    .then(motion.layer(front))
                    .background(LocalSurfaceTokens.current.canvasBackground)
                    .then(isolation)
            ) {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides if (front) owner else inactive) {
                    holder.SaveableStateProvider(entry.entryId) {
                        content(entry, front) {
                            if (front && motion.exit == null) motion.exit = Exit.Button
                        }
                    }
                }
                if (!front || motion.exit != null) {
                    Box(Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    })
                }
            }
        }
    }
}
