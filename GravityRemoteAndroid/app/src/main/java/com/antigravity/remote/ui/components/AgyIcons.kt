package com.antigravity.remote.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Antigravity 专属精密几何矢量图标体系（1:1 同步 iOS AntigravityIcons.swift 24×24 归一化坐标规范）
 */
enum class AgyIconKind {
    // 底部主导航 3 Tab
    WORKSPACE_TAB,
    THREADS_TAB,
    SETTINGS_TAB,

    // 顶栏与常用交互
    SEARCH,
    COMPOSE,
    REFRESH_ORBIT,
    VIEW_TREE,
    VIEW_TIMELINE,
    MORE_DOTS,
    CLOSE,

    // 工作区、项目与代码语义
    WORKSPACE_FOLDER,
    WORKSPACE_FOLDER_OPEN,
    NEW_PROJECT,
    GLOBAL_ORBIT,
    GIT_BRANCH,
    HOST_TERMINAL,
    CODE_FILES,
    DIFF_REVIEW,
    TERMINAL_COMMAND,

    // 对话、思考、计划与审批
    PLAN_CHECKLIST,
    SHIELD_APPROVAL,
    SPARKLE_TRACE,
    CONTEXT_GAUGE,
    SEND_ARROW,
    STOP_SQUARE,
    SLASH_COMMAND,
    PIN,
    STAR,
    COPY,
    SHARE,
    PLUS,
    ACTIVITY_PULSE
}

@Composable
fun AgyGlyph(
    kind: AgyIconKind,
    tint: Color,
    size: Dp = 18.dp,
    weight: Float = 1.65f,
    strokeWidth: Float? = null,
    filled: Boolean = false,
    modifier: Modifier = Modifier
) {
    val effectiveWeight = strokeWidth ?: weight
    val needsOffscreenClear = filled && (
        kind == AgyIconKind.WORKSPACE_TAB ||
            kind == AgyIconKind.THREADS_TAB ||
            (!filled && kind == AgyIconKind.SETTINGS_TAB)
        ) || (!filled && kind == AgyIconKind.SETTINGS_TAB)

    Canvas(
        modifier = modifier
            .size(size)
            .then(
                if (needsOffscreenClear) {
                    Modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                } else {
                    Modifier
                }
            )
    ) {
        val side = minOf(this.size.width, this.size.height)
        if (side <= 0f) return@Canvas
        val scale = side / 24f
        val ox = (this.size.width - side) * 0.5f
        val oy = (this.size.height - side) * 0.5f
        val strokePx = maxOf(1.15.dp.toPx(), (effectiveWeight * (side / 20f))) / scale

        withTransform({
            translate(left = ox, top = oy)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            drawAgyIcon(
                kind = kind,
                color = tint,
                lineWidth = strokePx,
                filled = filled
            )
        }
    }
}

private fun DrawScope.drawAgyIcon(
    kind: AgyIconKind,
    color: Color,
    lineWidth: Float,
    filled: Boolean
) {
    val stroke = Stroke(width = lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color = color, bm: BlendMode = BlendMode.SrcOver) {
        drawRoundRect(
            color = c,
            topLeft = Offset(x, y),
            size = Size(w, h),
            cornerRadius = CornerRadius(r, r),
            style = stroke,
            blendMode = bm
        )
    }

    fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color = color, bm: BlendMode = BlendMode.SrcOver) {
        drawRoundRect(
            color = c,
            topLeft = Offset(x, y),
            size = Size(w, h),
            cornerRadius = CornerRadius(r, r),
            style = Fill,
            blendMode = bm
        )
    }

    fun strokeLine(x1: Float, y1: Float, x2: Float, y2: Float, sw: Float = lineWidth, c: Color = color, bm: BlendMode = BlendMode.SrcOver) {
        drawLine(
            color = c,
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = sw,
            cap = StrokeCap.Round,
            blendMode = bm
        )
    }

    fun strokeCircle(cx: Float, cy: Float, r: Float, c: Color = color, bm: BlendMode = BlendMode.SrcOver) {
        drawCircle(color = c, radius = r, center = Offset(cx, cy), style = stroke, blendMode = bm)
    }

    fun fillCircle(cx: Float, cy: Float, r: Float, c: Color = color, bm: BlendMode = BlendMode.SrcOver) {
        drawCircle(color = c, radius = r, center = Offset(cx, cy), style = Fill, blendMode = bm)
    }

    when (kind) {
        // 1. 工作台 Tab：非对称 Bento 精密仪表盘
        AgyIconKind.WORKSPACE_TAB -> {
            if (filled) {
                fillRoundRect(3.0f, 3.2f, 7.8f, 17.6f, 2.5f)
                fillRoundRect(13.2f, 3.2f, 7.8f, 7.8f, 2.5f)
                fillRoundRect(13.2f, 13.2f, 7.8f, 7.6f, 2.5f)
                strokeLine(5.4f, 15.6f, 8.4f, 15.6f, c = Color.Transparent, bm = BlendMode.Clear)
                strokeLine(5.4f, 12.6f, 8.4f, 12.6f, c = Color.Transparent, bm = BlendMode.Clear)
                fillCircle(17.1f, 7.1f, 1.65f, c = Color.Transparent, bm = BlendMode.Clear)
            } else {
                strokeRoundRect(3.0f, 3.2f, 7.8f, 17.6f, 2.5f)
                strokeRoundRect(13.2f, 3.2f, 7.8f, 7.8f, 2.5f)
                strokeRoundRect(13.2f, 13.2f, 7.8f, 7.6f, 2.5f)
                fillCircle(17.1f, 7.1f, 1.35f)
                strokeLine(5.5f, 16.2f, 8.3f, 16.2f)
            }
        }

        // 2. 会话 / 工作区融合 Tab：Codex 风格侧栏工作区容器
        AgyIconKind.THREADS_TAB -> {
            if (filled) {
                fillRoundRect(2.8f, 3.6f, 18.4f, 16.8f, 3.4f)
                val sw = lineWidth * 0.92f
                strokeLine(8.8f, 5.4f, 8.8f, 18.6f, sw = sw, c = Color.Transparent, bm = BlendMode.Clear)
                strokeLine(11.6f, 9.2f, 18.0f, 9.2f, sw = sw, c = Color.Transparent, bm = BlendMode.Clear)
                strokeLine(11.6f, 13.2f, 16.4f, 13.2f, sw = sw, c = Color.Transparent, bm = BlendMode.Clear)
                fillCircle(5.8f, 9.2f, 1.2f, c = Color.Transparent, bm = BlendMode.Clear)
                fillCircle(5.8f, 13.4f, 1.0f, c = Color.Transparent, bm = BlendMode.Clear)
            } else {
                strokeRoundRect(2.8f, 3.6f, 18.4f, 16.8f, 3.4f)
                strokeLine(8.8f, 4.0f, 8.8f, 20.0f)
                fillCircle(5.8f, 9.2f, 1.15f)
                fillCircle(5.8f, 13.8f, 0.95f)
                strokeLine(11.8f, 9.2f, 18.0f, 9.2f)
                strokeLine(11.8f, 13.8f, 16.2f, 13.8f)
            }
        }

        // 3. 设置 Tab：精密工程滑杆三轨
        AgyIconKind.SETTINGS_TAB -> {
            strokeLine(3.2f, 6.4f, 20.8f, 6.4f)
            strokeLine(3.2f, 12.0f, 20.8f, 12.0f)
            strokeLine(3.2f, 17.6f, 20.8f, 17.6f)
            if (filled) {
                fillCircle(8.6f, 6.4f, 2.45f)
                fillCircle(15.8f, 12.0f, 2.45f)
                fillCircle(10.2f, 17.6f, 2.45f)
            } else {
                fillCircle(8.6f, 6.4f, 2.2f, c = Color.Transparent, bm = BlendMode.Clear)
                fillCircle(15.8f, 12.0f, 2.2f, c = Color.Transparent, bm = BlendMode.Clear)
                fillCircle(10.2f, 17.6f, 2.2f, c = Color.Transparent, bm = BlendMode.Clear)
                strokeCircle(8.6f, 6.4f, 2.15f)
                strokeCircle(15.8f, 12.0f, 2.15f)
                strokeCircle(10.2f, 17.6f, 2.15f)
            }
        }

        // 4. 精密几何放大镜
        AgyIconKind.SEARCH -> {
            strokeCircle(10.2f, 10.2f, 7.4f)
            strokeLine(15.6f, 15.6f, 21.4f, 21.4f)
        }

        // 5. 利落新建对话
        AgyIconKind.COMPOSE -> {
            val box = Path().apply {
                moveTo(13.0f, 3.4f)
                lineTo(5.8f, 3.4f)
                quadraticTo(2.6f, 3.4f, 2.6f, 6.6f)
                lineTo(2.6f, 18.2f)
                quadraticTo(2.6f, 21.4f, 5.8f, 21.4f)
                lineTo(17.4f, 21.4f)
                quadraticTo(20.6f, 21.4f, 20.6f, 18.2f)
                lineTo(20.6f, 11.0f)
            }
            drawPath(box, color = color, style = stroke)
            val pen = Path().apply {
                moveTo(9.6f, 14.4f)
                lineTo(10.8f, 10.4f)
                lineTo(18.4f, 2.8f)
                lineTo(21.4f, 5.8f)
                lineTo(13.8f, 13.4f)
                close()
            }
            drawPath(pen, color = color, style = stroke)
        }

        // 6. 双弧轨道刷新
        AgyIconKind.REFRESH_ORBIT -> {
            drawArc(
                color = color,
                startAngle = -155f,
                sweepAngle = 137f,
                useCenter = false,
                topLeft = Offset(3.4f, 3.4f),
                size = Size(17.2f, 17.2f),
                style = stroke
            )
            strokeLine(20.1f, 4.4f, 20.4f, 9.0f)
            strokeLine(16.0f, 8.6f, 20.4f, 9.0f)
            drawArc(
                color = color,
                startAngle = 25f,
                sweepAngle = 137f,
                useCenter = false,
                topLeft = Offset(3.4f, 3.4f),
                size = Size(17.2f, 17.2f),
                style = stroke
            )
            strokeLine(3.9f, 19.6f, 3.6f, 15.0f)
            strokeLine(8.0f, 15.4f, 3.6f, 15.0f)
        }

        // 7. Codex 项目树视图
        AgyIconKind.VIEW_TREE -> {
            val folder = Path().apply {
                moveTo(3.0f, 8.8f)
                lineTo(3.0f, 4.8f)
                quadraticTo(3.0f, 2.8f, 5.0f, 2.8f)
                lineTo(8.0f, 2.8f)
                lineTo(9.8f, 4.6f)
                lineTo(15.4f, 4.6f)
                quadraticTo(17.4f, 4.6f, 17.4f, 6.6f)
                lineTo(17.4f, 8.8f)
                quadraticTo(17.4f, 10.8f, 15.4f, 10.8f)
                lineTo(5.0f, 10.8f)
                quadraticTo(3.0f, 10.8f, 3.0f, 8.8f)
                close()
            }
            drawPath(folder, color = color, style = stroke)
            strokeLine(6.6f, 10.8f, 6.6f, 17.6f)
            strokeLine(6.6f, 15.0f, 21.0f, 15.0f)
            val branch = Path().apply {
                moveTo(6.6f, 17.0f)
                quadraticTo(6.6f, 20.2f, 9.8f, 20.2f)
                lineTo(18.6f, 20.2f)
            }
            drawPath(branch, color = color, style = stroke)
        }

        // 8. 时间流视图
        AgyIconKind.VIEW_TIMELINE -> {
            fillCircle(4.8f, 5.4f, 1.85f)
            fillCircle(4.8f, 12.0f, 1.85f)
            fillCircle(4.8f, 18.6f, 1.85f)
            strokeLine(9.8f, 5.4f, 21.2f, 5.4f)
            strokeLine(9.8f, 12.0f, 19.2f, 12.0f)
            strokeLine(9.8f, 18.6f, 16.4f, 18.6f)
        }

        // 9. 三点菜单
        AgyIconKind.MORE_DOTS -> {
            fillCircle(4.6f, 12.0f, 2.0f)
            fillCircle(12.0f, 12.0f, 2.0f)
            fillCircle(19.4f, 12.0f, 2.0f)
        }

        // 10. 关闭
        AgyIconKind.CLOSE -> {
            strokeLine(4.6f, 4.6f, 19.4f, 19.4f)
            strokeLine(19.4f, 4.6f, 4.6f, 19.4f)
        }

        // 11. 闭合项目工作区文件夹
        AgyIconKind.WORKSPACE_FOLDER -> {
            val p = Path().apply {
                moveTo(3.2f, 7.2f)
                quadraticTo(3.2f, 4.8f, 5.6f, 4.8f)
                lineTo(9.2f, 4.8f)
                lineTo(11.4f, 7.2f)
                lineTo(18.4f, 7.2f)
                quadraticTo(20.8f, 7.2f, 20.8f, 9.6f)
                lineTo(20.8f, 16.8f)
                quadraticTo(20.8f, 19.2f, 18.4f, 19.2f)
                lineTo(5.6f, 19.2f)
                quadraticTo(3.2f, 19.2f, 3.2f, 16.8f)
                close()
            }
            if (filled) {
                drawPath(p, color = color, style = Fill)
            } else {
                drawPath(p, color = color, style = stroke)
                strokeLine(7.0f, 13.6f, 12.8f, 13.6f)
            }
        }

        // 12. 展开项目工作区文件夹
        AgyIconKind.WORKSPACE_FOLDER_OPEN -> {
            val back = Path().apply {
                moveTo(3.2f, 17.2f)
                lineTo(3.2f, 7.0f)
                quadraticTo(3.2f, 4.8f, 5.4f, 4.8f)
                lineTo(9.0f, 4.8f)
                lineTo(11.0f, 7.0f)
                lineTo(17.6f, 7.0f)
                quadraticTo(19.6f, 7.0f, 19.6f, 9.0f)
                lineTo(19.6f, 10.6f)
            }
            drawPath(back, color = color, style = stroke)
            val front = Path().apply {
                moveTo(5.0f, 19.0f)
                lineTo(18.2f, 19.0f)
                quadraticTo(19.8f, 19.0f, 20.3f, 17.4f)
                lineTo(21.4f, 12.6f)
                quadraticTo(21.8f, 10.8f, 20.0f, 10.8f)
                lineTo(6.4f, 10.8f)
                quadraticTo(4.8f, 10.8f, 4.3f, 12.4f)
                lineTo(3.2f, 17.4f)
                quadraticTo(2.9f, 19.0f, 5.0f, 19.0f)
            }
            drawPath(front, color = color, style = stroke)
        }

        // 13. 新建项目工作区
        AgyIconKind.NEW_PROJECT -> {
            val p = Path().apply {
                moveTo(12.6f, 18.8f)
                lineTo(5.4f, 18.8f)
                quadraticTo(3.2f, 18.8f, 3.2f, 16.6f)
                lineTo(3.2f, 7.2f)
                quadraticTo(3.2f, 5.0f, 5.4f, 5.0f)
                lineTo(9.0f, 5.0f)
                lineTo(11.2f, 7.4f)
                lineTo(18.4f, 7.4f)
                quadraticTo(20.6f, 7.4f, 20.6f, 9.6f)
                lineTo(20.6f, 12.0f)
            }
            drawPath(p, color = color, style = stroke)
            strokeLine(17.4f, 14.2f, 17.4f, 20.0f)
            strokeLine(14.5f, 17.1f, 20.3f, 17.1f)
        }

        // 14. 全局工作区双轨道星环
        AgyIconKind.GLOBAL_ORBIT -> {
            strokeCircle(12.0f, 12.0f, 7.6f)
            rotate(degrees = -30f, pivot = Offset(12.0f, 12.0f)) {
                drawOval(
                    color = color,
                    topLeft = Offset(2.8f, 8.8f),
                    size = Size(18.4f, 6.4f),
                    style = stroke
                )
            }
            fillCircle(12.0f, 12.0f, 1.55f)
        }

        // 15. Git 分支
        AgyIconKind.GIT_BRANCH -> {
            strokeCircle(7.2f, 6.0f, 2.2f)
            strokeCircle(17.0f, 7.6f, 2.2f)
            strokeCircle(7.2f, 18.2f, 2.2f)
            strokeLine(7.2f, 8.2f, 7.2f, 16.0f)
            val curve = Path().apply {
                moveTo(17.0f, 9.8f)
                cubicTo(17.0f, 14.0f, 11.5f, 13.0f, 7.2f, 14.6f)
            }
            drawPath(curve, color = color, style = stroke)
        }

        // 16. 桌面主机终端
        AgyIconKind.HOST_TERMINAL -> {
            strokeRoundRect(3.0f, 4.2f, 18.0f, 12.4f, 2.6f)
            strokeLine(7.4f, 20.0f, 16.6f, 20.0f)
            strokeLine(12.0f, 16.6f, 12.0f, 19.8f)
            val prompt = Path().apply {
                moveTo(7.4f, 8.6f)
                lineTo(9.6f, 10.4f)
                lineTo(7.4f, 12.2f)
            }
            drawPath(prompt, color = color, style = stroke)
            strokeLine(11.6f, 12.2f, 14.8f, 12.2f)
        }

        // 17. 代码文件浏览
        AgyIconKind.CODE_FILES -> {
            val page = Path().apply {
                moveTo(6.8f, 3.4f)
                lineTo(14.2f, 3.4f)
                lineTo(18.6f, 7.8f)
                lineTo(18.6f, 18.6f)
                quadraticTo(18.6f, 20.6f, 16.6f, 20.6f)
                lineTo(6.8f, 20.6f)
                quadraticTo(4.8f, 20.6f, 4.8f, 18.6f)
                lineTo(4.8f, 5.4f)
                quadraticTo(4.8f, 3.4f, 6.8f, 3.4f)
                close()
            }
            drawPath(page, color = color, style = stroke)
            strokeLine(14.0f, 3.6f, 14.0f, 8.0f)
            strokeLine(14.0f, 8.0f, 18.4f, 8.0f)
            val chevL = Path().apply {
                moveTo(10.0f, 12.2f)
                lineTo(8.0f, 14.2f)
                lineTo(10.0f, 16.2f)
            }
            drawPath(chevL, color = color, style = stroke)
            val chevR = Path().apply {
                moveTo(13.6f, 12.2f)
                lineTo(15.6f, 14.2f)
                lineTo(13.6f, 16.2f)
            }
            drawPath(chevR, color = color, style = stroke)
        }

        // 18. Diff 审查
        AgyIconKind.DIFF_REVIEW -> {
            strokeRoundRect(3.2f, 4.0f, 17.6f, 16.0f, 2.8f)
            strokeLine(12.0f, 4.2f, 12.0f, 19.8f)
            strokeLine(5.8f, 12.0f, 9.4f, 12.0f)
            strokeLine(14.6f, 12.0f, 18.2f, 12.0f)
            strokeLine(16.4f, 10.2f, 16.4f, 13.8f)
        }

        // 19. 终端命令提示符 >_
        AgyIconKind.TERMINAL_COMMAND -> {
            val p = Path().apply {
                moveTo(4.6f, 7.4f)
                lineTo(9.8f, 12.0f)
                lineTo(4.6f, 16.6f)
            }
            drawPath(p, color = color, style = stroke)
            strokeLine(11.8f, 16.6f, 19.4f, 16.6f)
        }

        // 20. 执行计划清单
        AgyIconKind.PLAN_CHECKLIST -> {
            val check = Path().apply {
                moveTo(3.8f, 7.4f)
                lineTo(5.8f, 9.4f)
                lineTo(9.0f, 5.6f)
            }
            drawPath(check, color = color, style = stroke)
            strokeLine(11.6f, 7.6f, 20.0f, 7.6f)
            strokeCircle(6.2f, 13.2f, 1.55f)
            strokeLine(11.6f, 13.2f, 20.0f, 13.2f)
            strokeCircle(6.2f, 18.4f, 1.55f)
            strokeLine(11.6f, 18.4f, 17.4f, 18.4f)
        }

        // 21. 权限护盾
        AgyIconKind.SHIELD_APPROVAL -> {
            val s = Path().apply {
                moveTo(12.0f, 3.0f)
                lineTo(19.6f, 6.0f)
                lineTo(19.6f, 12.2f)
                cubicTo(19.6f, 16.6f, 16.0f, 19.3f, 12.0f, 20.8f)
                cubicTo(8.0f, 19.3f, 4.4f, 16.6f, 4.4f, 12.2f)
                lineTo(4.4f, 6.0f)
                close()
            }
            drawPath(s, color = color, style = stroke)
            val d = Path().apply {
                moveTo(12.0f, 8.6f)
                lineTo(14.6f, 11.4f)
                lineTo(12.0f, 14.2f)
                lineTo(9.4f, 11.4f)
                close()
            }
            drawPath(d, color = color, style = Fill)
        }

        // 22. 四芒菱星
        AgyIconKind.SPARKLE_TRACE -> {
            val star = Path().apply {
                moveTo(12.0f, 3.2f)
                quadraticTo(12.8f, 11.2f, 20.8f, 12.0f)
                quadraticTo(12.8f, 12.8f, 12.0f, 20.8f)
                quadraticTo(11.2f, 12.8f, 3.2f, 12.0f)
                quadraticTo(11.2f, 11.2f, 12.0f, 3.2f)
                close()
            }
            drawPath(star, color = color, style = if (filled) Fill else stroke)
        }

        // 23. 上下文仪表
        AgyIconKind.CONTEXT_GAUGE -> {
            drawArc(
                color = color,
                startAngle = 140f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = Offset(4.6f, 5.4f),
                size = Size(14.8f, 14.8f),
                style = stroke
            )
            strokeLine(12.0f, 12.8f, 16.0f, 8.8f)
            fillCircle(12.0f, 12.8f, 1.55f)
        }

        // 24. 发送上箭头
        AgyIconKind.SEND_ARROW -> {
            strokeLine(12.0f, 19.6f, 12.0f, 4.8f)
            val head = Path().apply {
                moveTo(6.0f, 10.6f)
                lineTo(12.0f, 4.4f)
                lineTo(18.0f, 10.6f)
            }
            drawPath(head, color = color, style = stroke)
        }

        // 25. 停止圆角方块
        AgyIconKind.STOP_SQUARE -> {
            fillRoundRect(6.0f, 6.0f, 12.0f, 12.0f, 2.6f)
        }

        // 26. 快捷指令 /
        AgyIconKind.SLASH_COMMAND -> {
            strokeLine(16.0f, 3.8f, 8.0f, 20.2f)
        }

        // 27. 图钉
        AgyIconKind.PIN -> {
            val p = Path().apply {
                moveTo(9.2f, 4.4f)
                lineTo(14.8f, 4.4f)
                lineTo(14.0f, 10.2f)
                lineTo(17.0f, 13.4f)
                lineTo(7.0f, 13.4f)
                lineTo(10.0f, 10.2f)
                close()
            }
            drawPath(p, color = color, style = if (filled) Fill else stroke)
            strokeLine(12.0f, 13.4f, 12.0f, 20.2f)
        }

        // 28. 星标
        AgyIconKind.STAR -> {
            val p = Path()
            val cx = 12f
            val cy = 12f
            val outer = 8.2f
            val inner = 3.7f
            for (i in 0 until 10) {
                val angle = -PI / 2.0 + i * PI / 5.0
                val r = if (i % 2 == 0) outer else inner
                val x = cx + (cos(angle) * r).toFloat()
                val y = cy + (sin(angle) * r).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            drawPath(p, color = color, style = if (filled) Fill else stroke)
        }

        // 29. 复制
        AgyIconKind.COPY -> {
            strokeRoundRect(8.6f, 8.4f, 11.2f, 12.0f, 2.2f)
            val back = Path().apply {
                moveTo(6.6f, 15.6f)
                lineTo(5.8f, 15.6f)
                quadraticTo(4.2f, 15.6f, 4.2f, 14.0f)
                lineTo(4.2f, 5.4f)
                quadraticTo(4.2f, 3.8f, 5.8f, 3.8f)
                lineTo(13.8f, 3.8f)
                quadraticTo(15.4f, 3.8f, 15.4f, 5.4f)
                lineTo(15.4f, 6.2f)
            }
            drawPath(back, color = color, style = stroke)
        }

        // 30. 分享
        AgyIconKind.SHARE -> {
            strokeLine(12.0f, 14.4f, 12.0f, 4.6f)
            val arrow = Path().apply {
                moveTo(8.2f, 8.2f)
                lineTo(12.0f, 4.4f)
                lineTo(15.8f, 8.2f)
            }
            drawPath(arrow, color = color, style = stroke)
            val tray = Path().apply {
                moveTo(5.0f, 13.0f)
                lineTo(5.0f, 18.2f)
                quadraticTo(5.0f, 20.0f, 6.8f, 20.0f)
                lineTo(17.2f, 20.0f)
                quadraticTo(19.0f, 20.0f, 19.0f, 18.2f)
                lineTo(19.0f, 13.0f)
            }
            drawPath(tray, color = color, style = stroke)
        }

        // 31. 加号
        AgyIconKind.PLUS -> {
            strokeLine(12.0f, 5.0f, 12.0f, 19.0f)
            strokeLine(5.0f, 12.0f, 19.0f, 12.0f)
        }

        // 32. 脉搏活动
        AgyIconKind.ACTIVITY_PULSE -> {
            val wave = Path().apply {
                moveTo(3.0f, 12.0f)
                lineTo(7.2f, 12.0f)
                lineTo(9.8f, 5.8f)
                lineTo(14.2f, 18.2f)
                lineTo(16.8f, 12.0f)
                lineTo(21.0f, 12.0f)
            }
            drawPath(wave, color = color, style = stroke)
        }
    }
}
