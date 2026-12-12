package com.antigravity.remote.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.state.MainTab
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.NotificationCountBadge
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 底部悬浮圆角胶囊导航栏（3 Tab 融合架构：工作台 / 会话 / 设置，
 * 采用原创 24×24 几何矢量图标与 iOS 信息风格红底白字数字角标）
 */
@Composable
fun FloatingMaterialNavBar(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    conversationsBadgeCount: Int = 0,
    onContentHeightMeasured: ((Dp) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val tabs = MainTab.entries
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelectTab by rememberUpdatedState(onSelectTab)

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var dragStretch by remember { mutableFloatStateOf(0f) }
    var lastHapticSlot by remember { mutableIntStateOf(selectedIndex) }
    val animatedSlot = remember { Animatable(selectedIndex.toFloat()) }

    LaunchedEffect(selectedIndex) {
        if (!isDragging) {
            animatedSlot.animateTo(
                targetValue = selectedIndex.toFloat(),
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 460f
                )
            )
        }
    }

    val activePosition = if (isDragging) dragFraction else animatedSlot.value
    val clampedPosition = activePosition.coerceIn(0f, tabs.lastIndex.toFloat())

    val liftProgress by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 420f
        ),
        label = "nav_pill_lift_progress"
    )
    val pillScaleX by animateFloatAsState(
        targetValue = if (isPressed) (1.11f + dragStretch) else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 430f
        ),
        label = "nav_pill_scale_x"
    )
    val pillScaleY by animateFloatAsState(
        targetValue = if (isPressed) (1.18f - dragStretch * 0.45f) else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 430f
        ),
        label = "nav_pill_scale_y"
    )
    val pillElevation by animateDpAsState(
        targetValue = if (isPressed) (if (tokens.isDark) 14.dp else 10.dp) else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 420f
        ),
        label = "nav_pill_elevation"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { size ->
                    if (size.height > 0 && onContentHeightMeasured != null) {
                        onContentHeightMeasured(with(density) { size.height.toDp() })
                    }
                }
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 328.dp)
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .shadow(
                        elevation = if (tokens.isDark) 14.dp else 8.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (tokens.isDark) 0.34f else 0.12f),
                        spotColor = Color.Black.copy(alpha = if (tokens.isDark) 0.34f else 0.12f)
                    )
                    .clip(CircleShape)
                    .background(tokens.navContainerBg)
                    .border(0.75.dp, tokens.navContainerBorder, CircleShape)
            )

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp)
            ) {
                val innerWidthPx = with(density) { maxWidth.toPx() }
                val slotWidthDp = maxWidth / tabs.size
                val slotWidthPx = (innerWidthPx / tabs.size).coerceAtLeast(1f)
                val touchSlopPx = with(density) { 6.dp.toPx() }
                val maxSlot = tabs.lastIndex.toFloat()

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(tabs.size, slotWidthPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startX = down.position.x
                                val startSlot = ((startX / slotWidthPx).toInt()).coerceIn(0, tabs.lastIndex)
                                val startPos = currentSelectedIndex.toFloat()

                                isPressed = true
                                var prevX = startX
                                var prevTime = down.uptimeMillis
                                var maxDragDistance = 0f
                                var currentDragSlot = startPos
                                lastHapticSlot = currentSelectedIndex

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        val dxTotal = change.position.x - startX
                                        maxDragDistance = maxOf(maxDragDistance, abs(dxTotal))

                                        if (maxDragDistance > touchSlopPx) {
                                            if (!isDragging) {
                                                isDragging = true
                                                dragFraction = currentDragSlot
                                            }
                                            change.consume()

                                            val rawTarget = if (startSlot == currentSelectedIndex) {
                                                startPos + dxTotal / slotWidthPx
                                            } else {
                                                (change.position.x - slotWidthPx * 0.5f) / slotWidthPx
                                            }

                                            val rubberBanded = when {
                                                rawTarget < 0f -> (rawTarget * 0.18f).coerceAtLeast(-0.12f)
                                                rawTarget > maxSlot -> maxSlot + ((rawTarget - maxSlot) * 0.18f).coerceAtMost(0.12f)
                                                else -> rawTarget
                                            }

                                            val dtMs = (change.uptimeMillis - prevTime).coerceAtLeast(8L)
                                            val speedPxPerMs = abs(change.position.x - prevX) / dtMs.toFloat()
                                            val targetStretch = ((speedPxPerMs / 2.4f) * 0.048f).coerceIn(0f, 0.052f)
                                            val edgeStretch = when {
                                                rubberBanded < 0f -> abs(rubberBanded) * 0.22f
                                                rubberBanded > maxSlot -> (rubberBanded - maxSlot) * 0.22f
                                                else -> 0f
                                            }
                                            dragStretch = (dragStretch * 0.55f + maxOf(targetStretch, edgeStretch) * 0.45f)
                                                .coerceIn(0f, 0.056f)

                                            prevX = change.position.x
                                            prevTime = change.uptimeMillis
                                            dragFraction = rubberBanded
                                            currentDragSlot = rubberBanded

                                            val hovered = rubberBanded.coerceIn(0f, maxSlot).roundToInt()
                                            if (hovered != lastHapticSlot) {
                                                lastHapticSlot = hovered
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }

                                    val wasDragging = isDragging
                                    val chosenIndex = if (!wasDragging || maxDragDistance <= touchSlopPx) {
                                        startSlot
                                    } else {
                                        currentDragSlot.coerceIn(0f, maxSlot).roundToInt()
                                    }

                                    scope.launch {
                                        if (wasDragging) {
                                            animatedSlot.snapTo(currentDragSlot)
                                        }
                                        isDragging = false
                                        if (chosenIndex != currentSelectedIndex) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            currentOnSelectTab(tabs[chosenIndex])
                                        }
                                        animatedSlot.animateTo(
                                            targetValue = chosenIndex.toFloat(),
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = 460f
                                            )
                                        )
                                    }
                                } finally {
                                    // 手势被取消或系统打断时确保始终复位，绝不卡在浮起态
                                    isPressed = false
                                    isDragging = false
                                    dragStretch = 0f
                                }
                            }
                        }
                ) {
                    val pillFillColor = if (tokens.isDark) {
                        lerp(
                            tokens.navHighlightPillBg,
                            Color.White.copy(alpha = 0.21f),
                            liftProgress
                        )
                    } else {
                        lerp(
                            tokens.navHighlightPillBg,
                            Color(0xFFCDE2FF).copy(alpha = 0.96f),
                            liftProgress
                        )
                    }

                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (activePosition * slotWidthPx).roundToInt(),
                                    y = 0
                                )
                            }
                            .width(slotWidthDp)
                            .fillMaxHeight()
                            .graphicsLayer {
                                scaleX = pillScaleX
                                scaleY = pillScaleY
                                translationY = -1.5.dp.toPx() * liftProgress
                                clip = false
                            }
                            .shadow(
                                elevation = pillElevation,
                                shape = CircleShape,
                                clip = false,
                                ambientColor = if (tokens.isDark) Color.Black.copy(alpha = 0.42f) else Color(0xFF3D7DF5).copy(alpha = 0.24f),
                                spotColor = if (tokens.isDark) Color.Black.copy(alpha = 0.42f) else Color(0xFF3D7DF5).copy(alpha = 0.24f)
                            )
                            .clip(CircleShape)
                            .background(pillFillColor)
                            .border(0.6.dp, tokens.navHighlightPillBorder, CircleShape)
                    )

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEachIndexed { idx, tab ->
                            val proximity = (1f - abs(clampedPosition - idx)).coerceIn(0f, 1f)
                            val contentColor = lerp(tokens.navInactiveContent, tokens.navActiveContent, proximity)
                            val isDominant = proximity > 0.55f
                            val itemLiftScale = 1f + 0.06f * proximity * liftProgress

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .graphicsLayer {
                                        scaleX = itemLiftScale
                                        scaleY = itemLiftScale
                                        translationY = -1.2.dp.toPx() * proximity * liftProgress
                                        clip = false
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    AgyGlyph(
                                        kind = tabGlyphKind(tab),
                                        size = 21.dp,
                                        tint = contentColor,
                                        strokeWidth = if (isDominant) 2.0f else 1.75f
                                    )
                                    if (tab == MainTab.CONVERSATIONS && conversationsBadgeCount > 0) {
                                        NotificationCountBadge(
                                            count = conversationsBadgeCount,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 12.dp, y = (-5).dp)
                                        )
                                    }
                                }
                                Text(
                                    text = tab.title,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (isDominant) FontWeight.SemiBold else FontWeight.Medium,
                                    color = contentColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

private fun tabGlyphKind(tab: MainTab): AgyIconKind = when (tab) {
    MainTab.WORKSPACE -> AgyIconKind.WORKSPACE_TAB
    MainTab.CONVERSATIONS -> AgyIconKind.THREADS_TAB
    MainTab.SETTINGS -> AgyIconKind.SETTINGS_TAB
}
