package com.antigravity.remote.ui.theme

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.R
import com.antigravity.remote.model.AntigravityModel
import com.antigravity.remote.model.AppAppearanceMode
import com.antigravity.remote.model.ConnectionHealth
import com.antigravity.remote.model.SurfaceMaterialPreference

object AntigravityColors {
    val BrandBlue = Color(0xFF3373F2)
    val InfoBlue = Color(0xFF3B82F6)
    val BrandCyan = Color(0xFF32A4E6)
    val OnlineGreen = Color(0xFF28B872)
    val WarningAmber = Color(0xFFE89A28)
    val DangerRed = Color(0xFFE5484D)
    val NotificationRed = Color(0xFFFF3B30)

    fun infoText(isDark: Boolean): Color =
        if (isDark) Color(0xFF6DA8FF) else Color(0xFF1D5CD6)

    fun successText(isDark: Boolean): Color =
        if (isDark) Color(0xFF40BA4F) else Color(0xFF137333)

    fun warningText(isDark: Boolean): Color =
        if (isDark) Color(0xFFF5B040) else Color(0xFFB06000)

    fun dangerText(isDark: Boolean): Color =
        if (isDark) Color(0xFFF7524A) else Color(0xFFC4211F)

    fun neutralMetaAccent(isDark: Boolean): Color =
        if (isDark) Color(0xFF99A1A6) else Color(0xFF5E6368)

    fun statusColor(health: ConnectionHealth, secondaryFallback: Color): Color = when (health) {
        is ConnectionHealth.Connected -> OnlineGreen
        is ConnectionHealth.Connecting, is ConnectionHealth.Reconnecting -> WarningAmber
        is ConnectionHealth.Offline -> DangerRed
        is ConnectionHealth.Idle -> secondaryFallback
    }

    fun statusTextColor(health: ConnectionHealth, isDark: Boolean, secondaryFallback: Color): Color = when (health) {
        is ConnectionHealth.Connected -> successText(isDark)
        is ConnectionHealth.Connecting, is ConnectionHealth.Reconnecting -> warningText(isDark)
        is ConnectionHealth.Offline -> dangerText(isDark)
        is ConnectionHealth.Idle -> secondaryFallback
    }
}

enum class StatusBadgeTone {
    INFO,
    SUCCESS,
    WARNING,
    DANGER,
    ACCENT,
    NEUTRAL
}

typealias SemanticBadgeTone = StatusBadgeTone

val NotificationRed: Color = AntigravityColors.NotificationRed
val SemanticBlue: Color = AntigravityColors.InfoBlue
val SemanticGreen: Color = AntigravityColors.OnlineGreen
val SemanticAmber: Color = AntigravityColors.WarningAmber
val SemanticRed: Color = AntigravityColors.DangerRed

/** 统一全 App 语义状态胶囊（1:1 对齐 iOS StatusBadgePill） */
@Composable
fun StatusBadgePill(
    text: String,
    tone: StatusBadgeTone = StatusBadgeTone.NEUTRAL,
    showPulseDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val isDark = tokens.isDark
    val fg = when (tone) {
        StatusBadgeTone.INFO -> AntigravityColors.infoText(isDark)
        StatusBadgeTone.SUCCESS -> AntigravityColors.successText(isDark)
        StatusBadgeTone.WARNING -> AntigravityColors.warningText(isDark)
        StatusBadgeTone.DANGER -> AntigravityColors.dangerText(isDark)
        StatusBadgeTone.ACCENT -> tokens.accentColor
        StatusBadgeTone.NEUTRAL -> AntigravityColors.neutralMetaAccent(isDark)
    }
    val dotColor = when (tone) {
        StatusBadgeTone.INFO -> AntigravityColors.InfoBlue
        StatusBadgeTone.SUCCESS -> AntigravityColors.OnlineGreen
        StatusBadgeTone.WARNING -> AntigravityColors.WarningAmber
        StatusBadgeTone.DANGER -> AntigravityColors.DangerRed
        StatusBadgeTone.ACCENT -> tokens.accentColor
        StatusBadgeTone.NEUTRAL -> tokens.secondaryText
    }
    val alpha = if (isDark) 0.16f else 0.10f
    val bg = when (tone) {
        StatusBadgeTone.INFO -> AntigravityColors.InfoBlue.copy(alpha = alpha)
        StatusBadgeTone.SUCCESS -> AntigravityColors.OnlineGreen.copy(alpha = alpha)
        StatusBadgeTone.WARNING -> AntigravityColors.WarningAmber.copy(alpha = alpha)
        StatusBadgeTone.DANGER -> AntigravityColors.DangerRed.copy(alpha = alpha)
        StatusBadgeTone.ACCENT -> tokens.accentSubtleBg
        StatusBadgeTone.NEUTRAL -> tokens.subtleFill
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 8.5.dp, vertical = 3.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.5.dp)
    ) {
        if (showPulseDot) {
            LiveStatusDot(color = dotColor, isPulsing = true, modifier = Modifier.size(9.dp))
        }
        Text(
            text = text,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1
        )
    }
}

/** iOS 信息通知风格红底白字圆形数字角标 */
@Composable
fun NotificationCountBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    if (count <= 0) return
    val label = if (count > 99) "99+" else count.toString()
    val horizontalPad = if (label.length == 1) 0.dp else 4.5.dp
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(AntigravityColors.NotificationRed)
            .padding(horizontal = horizontalPad)
            .size(
                width = if (label.length == 1) 18.dp else Dp.Unspecified,
                height = 18.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = if (label.length > 2) 10.sp else 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1
        )
    }
}

data class AntigravitySurfaceTokens(
    val isDark: Boolean,
    val material: SurfaceMaterialPreference,
    val canvasBackground: Color,
    val cardSurface: Color,
    val cardBorder: Color,
    val subtleFill: Color,
    val elevatedSurface: Color,
    val pillSurface: Color,
    val pillBorder: Color,
    val navContainerBg: Color,
    val navContainerBorder: Color,
    val navHighlightPillBg: Color,
    val navHighlightPillBorder: Color,
    val navActiveContent: Color,
    val navInactiveContent: Color,
    val composerSurface: Color,
    val composerBorder: Color,
    val userBubbleBg: Color,
    val userBubbleBorder: Color,
    val accentText: Color,
    val accentColor: Color,
    val accentSubtleBg: Color,
    val accentSolidFill: Color,
    val accentSolidContent: Color,
    val primaryActionBg: Color,
    val primaryActionContent: Color,
    val listBackground: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val tertiaryText: Color
) {
    val infoText: Color get() = AntigravityColors.infoText(isDark)
    val infoBg: Color get() = AntigravityColors.InfoBlue.copy(alpha = if (isDark) 0.16f else 0.10f)
    val successText: Color get() = AntigravityColors.successText(isDark)
    val warningText: Color get() = AntigravityColors.warningText(isDark)
    val dangerText: Color get() = AntigravityColors.dangerText(isDark)
    val successBg: Color get() = AntigravityColors.OnlineGreen.copy(alpha = if (isDark) 0.16f else 0.10f)
    val warningBg: Color get() = AntigravityColors.WarningAmber.copy(alpha = if (isDark) 0.16f else 0.10f)
    val dangerBg: Color get() = AntigravityColors.DangerRed.copy(alpha = if (isDark) 0.16f else 0.10f)
}

val LocalSurfaceTokens = staticCompositionLocalOf {
    buildSurfaceTokens(isDark = true, material = SurfaceMaterialPreference.FROSTED_TRANSLUCENT)
}

fun buildSurfaceTokens(isDark: Boolean, material: SurfaceMaterialPreference): AntigravitySurfaceTokens {
    val frosted = material == SurfaceMaterialPreference.FROSTED_TRANSLUCENT
    return if (isDark) {
        AntigravitySurfaceTokens(
            isDark = true,
            material = material,
            // 纯净中性炭黑与石墨淡灰 4 级阶梯（零蓝偏）：画布 #0E0E10 -> 卡片 #18181B -> 浮层/胶囊 #202024 -> 气泡 #26262B
            canvasBackground = Color(0xFF0E0E10),
            cardSurface = if (frosted) Color(0xFF18181B).copy(alpha = 0.94f) else Color(0xFF18181B),
            cardBorder = Color.White.copy(alpha = if (frosted) 0.085f else 0.075f),
            subtleFill = Color.White.copy(alpha = 0.065f),
            elevatedSurface = Color(0xFF212125),
            pillSurface = if (frosted) Color(0xFF1F1F23).copy(alpha = 0.94f) else Color(0xFF212125),
            pillBorder = Color.White.copy(alpha = 0.11f),
            navContainerBg = if (frosted) Color(0xFF1B1B1F).copy(alpha = 0.93f) else Color(0xFF1D1D21),
            navContainerBorder = Color.White.copy(alpha = 0.105f),
            navHighlightPillBg = if (frosted) Color.White.copy(alpha = 0.135f) else Color.White.copy(alpha = 0.115f),
            navHighlightPillBorder = Color.White.copy(alpha = 0.14f),
            navActiveContent = Color(0xFFF4F4F6),
            navInactiveContent = Color(0xFF8E8E96),
            composerSurface = if (frosted) Color(0xFF1A1A1E).copy(alpha = 0.96f) else Color(0xFF1C1C20),
            composerBorder = Color.White.copy(alpha = 0.115f),
            userBubbleBg = Color(0xFF26262B),
            userBubbleBorder = Color.White.copy(alpha = 0.11f),
            accentText = Color(0xFFD2D5DD),
            accentColor = Color(0xFFD4D7DF),
            accentSubtleBg = Color.White.copy(alpha = 0.105f),
            accentSolidFill = Color(0xFF2F2F36),
            accentSolidContent = Color(0xFFF6F6F8),
            primaryActionBg = Color(0xFFEAEAEF),
            primaryActionContent = Color(0xFF111114),
            listBackground = Color(0xFF0E0E10),
            primaryText = Color(0xFFF3F3F5),
            secondaryText = Color(0xFF9A9AA3),
            tertiaryText = Color(0xFF6C6C75)
        )
    } else {
        AntigravitySurfaceTokens(
            isDark = false,
            material = material,
            // 统一冷白 4 级阶梯（保持原浅色模式质感不变）：画布 #F3F5FA -> 卡片/浮岛 #FFFFFF -> 轻灰槽 Slate 4.5% -> 用户气泡冰蓝白 #EAF1FF
            canvasBackground = Color(0xFFF3F5FA),
            cardSurface = Color.White,
            cardBorder = Color(0xFF0F172A).copy(alpha = 0.065f),
            subtleFill = Color(0xFF0F172A).copy(alpha = 0.048f),
            elevatedSurface = Color.White,
            pillSurface = if (frosted) Color.White.copy(alpha = 0.94f) else Color.White,
            pillBorder = Color(0xFF0F172A).copy(alpha = 0.075f),
            navContainerBg = if (frosted) Color.White.copy(alpha = 0.94f) else Color.White,
            navContainerBorder = Color(0xFF0F172A).copy(alpha = 0.075f),
            navHighlightPillBg = Color(0xFFE6F0FF),
            navHighlightPillBorder = Color(0xFF2B67E5).copy(alpha = 0.10f),
            navActiveContent = Color(0xFF2B67E5),
            navInactiveContent = Color(0xFF5C6678),
            composerSurface = if (frosted) Color.White.copy(alpha = 0.98f) else Color.White,
            composerBorder = Color(0xFF0F172A).copy(alpha = 0.09f),
            userBubbleBg = Color(0xFFEBF2FF),
            userBubbleBorder = Color(0xFF3373F2).copy(alpha = 0.16f),
            accentText = Color(0xFF2B67E5),
            accentColor = AntigravityColors.BrandBlue,
            accentSubtleBg = AntigravityColors.BrandBlue.copy(alpha = 0.13f),
            accentSolidFill = AntigravityColors.BrandBlue,
            accentSolidContent = Color.White,
            primaryActionBg = AntigravityColors.BrandBlue,
            primaryActionContent = Color.White,
            listBackground = Color(0xFFF3F5FA),
            primaryText = Color(0xFF111827),
            secondaryText = Color(0xFF5C6678),
            tertiaryText = Color(0xFF8C96A8)
        )
    }
}

private val LightColors = lightColorScheme(
    primary = AntigravityColors.BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0ECFF),
    onPrimaryContainer = Color(0xFF0F2F73),
    secondary = AntigravityColors.BrandCyan,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6EEFA),
    onSecondaryContainer = Color(0xFF1E3A5F),
    background = Color(0xFFF3F5FA),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFECEFF6),
    onSurfaceVariant = Color(0xFF5C6678),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF4F6FA),
    surfaceContainerHighest = Color(0xFFEAEFF7),
    surfaceTint = Color.Transparent,
    outline = Color(0x1F0F172A),
    outlineVariant = Color(0x120F172A),
    error = AntigravityColors.DangerRed
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFD8DAE0),
    onPrimary = Color(0xFF121215),
    primaryContainer = Color(0xFF2B2B31),
    onPrimaryContainer = Color(0xFFF2F2F5),
    secondary = Color(0xFFA6A6B0),
    onSecondary = Color(0xFF141418),
    secondaryContainer = Color(0xFF24242A),
    onSecondaryContainer = Color(0xFFE2E2E8),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFF3F3F5),
    surface = Color(0xFF18181B),
    onSurface = Color(0xFFF3F3F5),
    surfaceVariant = Color(0xFF222227),
    onSurfaceVariant = Color(0xFF9A9AA3),
    surfaceContainerLowest = Color(0xFF0B0B0D),
    surfaceContainerLow = Color(0xFF141417),
    surfaceContainer = Color(0xFF1A1A1E),
    surfaceContainerHigh = Color(0xFF212126),
    surfaceContainerHighest = Color(0xFF28282E),
    surfaceTint = Color.Transparent,
    outline = Color(0x24FFFFFF),
    outlineVariant = Color(0x14FFFFFF),
    error = AntigravityColors.DangerRed
)

@Composable
fun AntigravityTheme(
    appearanceMode: AppAppearanceMode,
    surfaceMaterial: SurfaceMaterialPreference,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearanceMode) {
        AppAppearanceMode.SYSTEM -> systemDark
        AppAppearanceMode.LIGHT -> false
        AppAppearanceMode.DARK -> true
    }
    val tokens = buildSurfaceTokens(isDark = isDark, material = surfaceMaterial)
    val colorScheme = if (isDark) DarkColors else LightColors

    CompositionLocalProvider(LocalSurfaceTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

/** 克制、透气的环境画布背景：极柔和冷光呼吸层，不抢主内容视觉焦点 */
@Composable
fun AmbientCanvasBackground(modifier: Modifier = Modifier) {
    val tokens = LocalSurfaceTokens.current
    val isDark = tokens.isDark
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvasBackground)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topGlowRadius = size.minDimension * 0.92f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (isDark) Color.White.copy(alpha = 0.032f)
                        else AntigravityColors.BrandBlue.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = Offset(0f, 0f),
                    radius = topGlowRadius
                ),
                radius = topGlowRadius,
                center = Offset(0f, 0f)
            )
            val bottomGlowRadius = size.minDimension * 0.96f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (isDark) Color(0xFFD4D4D8).copy(alpha = 0.022f)
                        else AntigravityColors.BrandCyan.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = Offset(size.width, size.height),
                    radius = bottomGlowRadius
                ),
                radius = bottomGlowRadius,
                center = Offset(size.width, size.height)
            )
        }
    }
}

/** 统一 GravityRemote 无白底透明彩虹三段徽标 */
@Composable
fun AntigravityAppIconBadge(size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.antigravity_logo),
            contentDescription = "GravityRemote",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun AntigravityBrandMark(
    iconSize: Dp = 24.dp,
    showWordmark: Boolean = true,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AntigravityAppIconBadge(size = iconSize)
        if (showWordmark) {
            Text(
                text = "GravityRemote",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp,
                color = tokens.primaryText
            )
        }
    }
}

@Composable
fun LiveStatusDot(
    color: Color,
    isPulsing: Boolean,
    modifier: Modifier = Modifier
) {
    val pulseScale = if (isPulsing) {
        val transition = rememberInfiniteTransition(label = "status_dot")
        val s by transition.animateFloat(
            initialValue = 0.75f,
            targetValue = 1.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse_scale"
        )
        s
    } else 1f

    Box(modifier = modifier.size(14.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (isPulsing) {
                val alpha = 0.7f - ((pulseScale - 0.75f) / 0.5f) * 0.55f
                drawCircle(
                    color = color.copy(alpha = alpha.coerceIn(0.15f, 0.7f) * 0.5f),
                    radius = (size.minDimension / 2f) * pulseScale * 0.85f
                )
            }
            drawCircle(
                color = color,
                radius = 3.75.dp.toPx()
            )
        }
    }
}

@Composable
fun OfficialModelLogo(
    model: AntigravityModel,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    when (model) {
        AntigravityModel.GEMINI_4_NEON,
        AntigravityModel.GEMINI_4_CARBON,
        AntigravityModel.GEMINI_4_HYDROGEN -> {
            Image(
                painter = painterResource(R.drawable.brand_gemini_logo),
                contentDescription = model.title,
                contentScale = ContentScale.Fit,
                modifier = modifier.size(size)
            )
        }

        AntigravityModel.ORCHESTRATOR -> {
            Image(
                painter = painterResource(R.drawable.antigravity_logo),
                contentDescription = model.title,
                contentScale = ContentScale.Fit,
                modifier = modifier.size(size)
            )
        }

        AntigravityModel.CLAUDE_OPUS_55,
        AntigravityModel.CLAUDE_SONNET_55 -> {
            Image(
                painter = painterResource(R.drawable.ic_brand_claude),
                contentDescription = model.title,
                contentScale = ContentScale.Fit,
                modifier = modifier.size(size)
            )
        }
    }
}
