package com.antigravity.remote.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 为消息列表或可滚动内容区提供自然、防误触的软键盘收起手势：
 * 1. 用户主动纵向滑动（含内容不足一屏时的短列表上滑/下滑）自动收起输入法，绝不因程序自动滚底误触发；
 * 2. 轻点未被子组件消费的空白区域自动收起输入法，不干扰按钮点击、文件芯片、长按菜单与划词复制。
 */
fun Modifier.dismissKeyboardOnScrollOrBlankTap(): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val navBarInsets = WindowInsets.navigationBars

    val scrollThresholdPx = with(density) { 8.dp.toPx() }
    val pointerSwipeThresholdPx = with(density) { 14.dp.toPx() }
    val imeOpenMarginPx = with(density) { 36.dp.roundToPx() }

    fun isKeyboardShown(): Boolean {
        val imeBottom = imeInsets.getBottom(density)
        val navBottom = navBarInsets.getBottom(density)
        return imeBottom > navBottom + imeOpenMarginPx
    }

    fun dismissNow() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    val nestedConnection = remember(focusManager, keyboardController, density) {
        object : NestedScrollConnection {
            private var verticalDragAccum = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val absY = abs(available.y)
                val absX = abs(available.x)
                if (absY > absX && absY > 0.5f) {
                    verticalDragAccum += absY
                    if (verticalDragAccum >= scrollThresholdPx && isKeyboardShown()) {
                        verticalDragAccum = 0f
                        dismissNow()
                    }
                } else if (absX > absY) {
                    verticalDragAccum = 0f
                }
                return Offset.Zero
            }
        }
    }

    this
        .nestedScroll(nestedConnection)
        .pointerInput(focusManager, keyboardController, density) {
            awaitEachGesture {
                // 仅在 Initial 阶段观察单指纵向拖拽（绝不 consume），解决短会话内容不足一屏时无法滚出 NestedScroll 的问题
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!isKeyboardShown()) return@awaitEachGesture

                val startPos = down.position
                val startTime = down.uptimeMillis
                var dismissedBySwipe = false
                var movedBeyondSlop = false
                val touchSlop = viewConfiguration.touchSlop
                val longPressTimeout = viewConfiguration.longPressTimeoutMillis

                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val dx = change.position.x - startPos.x
                    val dy = change.position.y - startPos.y
                    val dist = hypot(dx, dy)

                    if (dist > touchSlop) {
                        movedBeyondSlop = true
                    }

                    if (!dismissedBySwipe &&
                        abs(dy) >= pointerSwipeThresholdPx &&
                        abs(dy) > abs(dx) * 1.25f &&
                        isKeyboardShown()
                    ) {
                        dismissedBySwipe = true
                        dismissNow()
                    }

                    if (!change.pressed) {
                        val elapsed = change.uptimeMillis - startTime
                        // 抬手时未移动、非长按，且没有任何子控件（按钮/气泡菜单/选词）消费该点击 -> 轻点空白收起键盘
                        if (!dismissedBySwipe &&
                            !movedBeyondSlop &&
                            elapsed < longPressTimeout &&
                            !change.isConsumed &&
                            isKeyboardShown()
                        ) {
                            dismissNow()
                        }
                        break
                    }
                }
            }
        }
}

@Composable
fun rememberKeyboardDismisser(): () -> Unit {
    val focusManager: FocusManager = LocalFocusManager.current
    val keyboardController: SoftwareKeyboardController? = LocalSoftwareKeyboardController.current
    return remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
}
