package com.antigravity.remote.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.ThinkingEffortLevel
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private data class StarDustParticle(
    val yNorm: Double,
    val phase: Double,
    val threshold: Double,
    val brightness: Double
)

private val STAR_PARTICLES: List<StarDustParticle> by lazy {
    val count = 22
    val slots = intArrayOf(10, 21, 1, 8, 19, 6, 17, 4, 15, 2, 13, 20, 0, 11, 18, 9, 16, 7, 14, 5, 12, 3)
    val goldenRatio = 0.6180339887498949
    val raw = MutableList(count) { i ->
        val v = (((i + 1).toLong() * 2654435761L * 61L) and 0xFFFFFFFFL)
        val h = ((v shr 8) % 1000L) / 1000.0
        val b = 0.5 + 0.5 * h
        val phase = ((i + 1) * goldenRatio) % 1.0
        StarDustParticle(0.0, phase, i.toDouble() / count.toDouble(), b)
    }
    val sortedIndices = raw.indices.sortedBy { raw[it].phase }
    for ((rank, idx) in sortedIndices.withIndex()) {
        val yNorm = (8.0 + (slots[rank].toDouble() / (count - 1).toDouble()) * 84.0) / 100.0
        raw[idx] = raw[idx].copy(yNorm = yNorm)
    }
    raw
}

/**
 * 复刻 Obsidian Prism Gemini 思考强度能量滑杆（Material 3 滑块平替 + 22 颗黄金比星尘粒子 + 扫光）
 */
@Composable
fun EffortMaterialSlider(
    selectedEffort: ThinkingEffortLevel,
    supportedEfforts: List<ThinkingEffortLevel>,
    onSelectEffort: (ThinkingEffortLevel) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val levels = if (supportedEfforts.isEmpty()) ThinkingEffortLevel.entries else supportedEfforts
    val currentOnSelect by rememberUpdatedState(onSelectEffort)
    val currentEffort by rememberUpdatedState(selectedEffort)

    val selectedIndex = levels.indexOf(selectedEffort).let { if (it >= 0) it else max(0, levels.size - 1) }
    val snappedProgress = selectedIndex.toFloat() / max(1, levels.size - 1).toFloat()

    var dragProgress by remember { mutableStateOf<Float?>(null) }
    var isDragging by remember { mutableStateOf(false) }

    val animatedProgress by animateFloatAsState(
        targetValue = dragProgress ?: snappedProgress,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "effort_progress"
    )
    val progress = (dragProgress ?: animatedProgress).coerceIn(0f, 1f)

    val energyStart = 0.34f
    val energyEnd = 0.72f
    val energyLevel = if (progress > energyStart) {
        ((progress - energyStart) / max(0.001f, 1f - energyStart)).coerceIn(0f, 1f)
    } else 0f

    var frameSeconds by remember { mutableStateOf(0.0) }
    // 拖拽中全速跟手刷新，静止态大幅降频（避免默认 HIGH 档位常驻 120fps 满帧耗电）
    LaunchedEffect(energyLevel > 0.01f, isDragging) {
        if (energyLevel > 0.01f) {
            if (isDragging) {
                var startNanos = 0L
                while (true) {
                    withFrameNanos { frameNanos ->
                        if (startNanos == 0L) startNanos = frameNanos
                        frameSeconds = (frameNanos - startNanos) / 1_000_000_000.0
                    }
                }
            } else {
                var t = frameSeconds
                while (true) {
                    delay(66L)
                    t += 0.066
                    frameSeconds = t
                }
            }
        }
    }

    val knobSize = 28.dp
    val knobScale by animateFloatAsState(
        targetValue = if (isDragging) 1.08f else 1.0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 500f),
        label = "knob_scale"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(knobSize)
        ) {
            val trackWidthPx = with(density) { maxWidth.toPx() }
            val knobPx = with(density) { knobSize.toPx() }
            val usableSpanPx = max(1f, trackWidthPx - knobPx)
            val fillWidthDp = with(density) { (knobPx + usableSpanPx * progress).toDp() }
            val knobOffsetPx = usableSpanPx * progress

            fun handlePositionX(xPx: Float) {
                val clamped = ((xPx - knobPx * 0.5f) / usableSpanPx).coerceIn(0f, 1f)
                dragProgress = clamped
                val nearestIdx = (clamped * max(1, levels.size - 1)).roundToInt()
                val target = levels[nearestIdx.coerceIn(0, levels.lastIndex)]
                if (target != currentEffort) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnSelect(target)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(levels, usableSpanPx) {
                        detectTapGestures { offset ->
                            handlePositionX(offset.x)
                            dragProgress = null
                        }
                    }
                    .pointerInput(levels, usableSpanPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                handlePositionX(offset.x)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                handlePositionX(change.position.x)
                            },
                            onDragEnd = {
                                dragProgress = null
                                isDragging = false
                            },
                            onDragCancel = {
                                dragProgress = null
                                isDragging = false
                            }
                        )
                    }
            ) {
                // 1. 轨道底座（高能量带紫辉外晕）
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .shadow(
                            elevation = (energyLevel * 10f).dp,
                            shape = CircleShape,
                            ambientColor = Color(0xFFA855F7).copy(alpha = energyLevel * 0.55f),
                            spotColor = Color(0xFFA855F7).copy(alpha = energyLevel * 0.55f)
                        )
                        .clip(CircleShape)
                        .background(Color(0xFF7F7F91).copy(alpha = 0.18f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                )

                // 2. 动态渐变填充 + 扫光 + 22 颗星尘粒子
                Box(
                    modifier = Modifier
                        .width(fillWidthDp)
                        .fillMaxHeight()
                        .clip(CircleShape)
                ) {
                    val fillColors = computeFillColors(progress, energyStart, energyEnd)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.horizontalGradient(colors = fillColors))
                    )

                    if (energyLevel > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xFF3B1278).copy(alpha = energyLevel),
                                            Color(0xFF6E29D9).copy(alpha = energyLevel),
                                            Color(0xFF9433EB).copy(alpha = energyLevel),
                                            Color(0xFFBF85FC).copy(alpha = energyLevel)
                                        )
                                    )
                                )
                        )

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val t = frameSeconds

                            // 2.4s 右→左高光扫光层
                            val sweepPhase = ((t / 2.4) % 1.0).toFloat()
                            val sweepWidth = max(48.dp.toPx(), w)
                            val offsetX = w * (1f - 2f * sweepPhase)
                            drawRect(
                                brush = Brush.linearGradient(
                                    0.18f to Color.Transparent,
                                    0.50f to Color.White.copy(alpha = 0.32f * energyLevel),
                                    0.82f to Color.Transparent,
                                    start = Offset(offsetX, h * 0.2f),
                                    end = Offset(offsetX + sweepWidth, h * 0.8f)
                                )
                            )

                            // 22 颗黄金比确定性星尘粒子
                            val speed = 0.28 + 0.30 * energyLevel
                            val starOpacity = min(1.0, energyLevel * 1.25)
                            for (p in STAR_PARTICLES) {
                                if (energyLevel < p.threshold * 0.72) continue
                                val prog = (p.phase + t * speed) % 1.0
                                val x = (w * (1.0 - prog)).toFloat()
                                val y = (h * p.yNorm).toFloat()
                                val fade = when {
                                    prog < 0.06 -> prog / 0.06
                                    prog > 0.94 -> (1.0 - prog) / 0.06
                                    else -> 1.0
                                }
                                val alpha = (p.brightness * fade * starOpacity).toFloat().coerceIn(0f, 1f)
                                val dotRadius = (1.5.dp.toPx() * p.brightness).toFloat()
                                drawCircle(
                                    color = Color(0xFFD9B5FC).copy(alpha = alpha * 0.45f),
                                    radius = dotRadius * 2.1f,
                                    center = Offset(x, y)
                                )
                                drawCircle(
                                    color = Color(0xFFF5F2FF).copy(alpha = alpha),
                                    radius = dotRadius,
                                    center = Offset(x, y)
                                )
                            }
                        }
                    }
                }

                // 3. 离散刻度线
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tickW = 2.dp.toPx()
                    val tickH = 8.dp.toPx()
                    val centerY = size.height * 0.5f
                    levels.forEachIndexed { idx, _ ->
                        val tickPct = idx.toFloat() / max(1, levels.size - 1).toFloat()
                        val tickX = knobPx * 0.5f + usableSpanPx * tickPct
                        val isCovered = progress + 0.02f >= tickPct
                        drawRoundRect(
                            color = if (isCovered) Color.White.copy(alpha = 0.65f) else tokens.primaryText.copy(alpha = 0.22f),
                            topLeft = Offset(tickX - tickW * 0.5f, centerY - tickH * 0.5f),
                            size = androidx.compose.ui.geometry.Size(tickW, tickH),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx())
                        )
                    }
                }

                // 4. Material 3 缎面圆形滑块（平替液态玻璃圆形游标）
                Box(
                    modifier = Modifier
                        .offset { IntOffset(knobOffsetPx.roundToInt(), 0) }
                        .size(knobSize)
                        .graphicsLayer {
                            scaleX = knobScale
                            scaleY = knobScale
                        }
                        .shadow(elevation = 4.dp, shape = CircleShape)
                        .clip(CircleShape)
                        .background(
                            if (tokens.isDark) Color(0xFFE9EEFA).copy(alpha = 0.92f) else Color.White
                        )
                        .border(
                            width = 0.9.dp,
                            color = if (isDragging) Color.White else Color.White.copy(alpha = 0.55f),
                            shape = CircleShape
                        )
                )
            }
        }

        // 5. 档位短标签（支持直接点击切换）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            levels.forEachIndexed { idx, level ->
                val isSelected = level == selectedEffort
                val align = when (idx) {
                    0 -> TextAlign.Start
                    levels.lastIndex -> TextAlign.End
                    else -> TextAlign.Center
                }
                Text(
                    text = level.shortTitle,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) effortLabelColor(level, tokens.secondaryText) else tokens.secondaryText,
                    textAlign = align,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (level != selectedEffort) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectEffort(level)
                            }
                        }
                )
            }
        }
    }
}

private fun effortLabelColor(level: ThinkingEffortLevel, fallback: Color): Color = when (level) {
    ThinkingEffortLevel.EXTRA -> Color(0xFFA855F7)
    ThinkingEffortLevel.HIGH -> Color(0xFF7C3AED)
    else -> AntigravityColors.BrandBlue
}

private fun computeFillColors(progress: Float, energyStart: Float, energyEnd: Float): List<Color> {
    val geminiBlue = Color(0xFF4D93F8)
    val midPurple = Color(0xFF9333EA)
    val deepViolet = Color(0xFF4C1D95)

    if (progress <= energyStart + 0.0001f) {
        return listOf(geminiBlue, geminiBlue)
    }
    if (progress <= energyEnd + 0.0001f) {
        val t = ((progress - energyStart) / max(0.001f, energyEnd - energyStart)).coerceIn(0f, 1f)
        return listOf(geminiBlue, androidx.compose.ui.graphics.lerp(geminiBlue, midPurple, t))
    }
    val t = ((progress - energyEnd) / max(0.001f, 1f - energyEnd)).coerceIn(0f, 1f)
    return listOf(geminiBlue, midPurple, androidx.compose.ui.graphics.lerp(midPurple, deepViolet, t))
}
