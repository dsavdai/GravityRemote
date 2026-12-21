package com.antigravity.remote.ui.theme

import android.os.Build
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.defaultMinSize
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

@Composable
fun StatusBadgePill(
    text: String,
    tone: StatusBadgeTone = StatusBadgeTone.NEUTRAL,
    showPulseDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    val (fill, content) = with(MaterialTheme.colorScheme) {
        when (tone) {
            StatusBadgeTone.INFO -> secondaryContainer to onSecondaryContainer
            StatusBadgeTone.SUCCESS, StatusBadgeTone.ACCENT -> primaryContainer to onPrimaryContainer
            StatusBadgeTone.WARNING -> tertiaryContainer to onTertiaryContainer
            StatusBadgeTone.DANGER -> errorContainer to onErrorContainer
            StatusBadgeTone.NEUTRAL -> surfaceContainerHighest to onSurfaceVariant
        }
    }
    val bg by animateColorAsState(fill, ExpressiveMotion.effects(), label = "badge fill")
    val fg by animateColorAsState(content, ExpressiveMotion.effects(), label = "badge text")
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.5.dp)
    ) {
        if (showPulseDot) {
            LiveStatusDot(color = fg, isPulsing = true, modifier = Modifier.size(9.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1
        )
    }
}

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
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error)
            .padding(horizontal = horizontalPad)
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = if (label.length > 2) 10.sp else 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onError,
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

internal val LightColors = lightColorScheme(
    primary = Color(0xFF3456A5),
    onPrimary = Color(0xFFFBFAFF),
    primaryContainer = Color(0xFFDCE2FF),
    onPrimaryContainer = Color(0xFF10295C),
    secondary = Color(0xFF505D79),
    onSecondary = Color(0xFFF9FAFF),
    secondaryContainer = Color(0xFFDCE3F9),
    onSecondaryContainer = Color(0xFF18253D),
    tertiary = Color(0xFF704077),
    onTertiary = Color(0xFFFFF7FB),
    tertiaryContainer = Color(0xFFF9D8FF),
    onTertiaryContainer = Color(0xFF41194B),
    surface = Color(0xFFF9F9FF),
    onSurface = Color(0xFF191B23),
    background = Color(0xFFF9F9FF),
    onBackground = Color(0xFF191B23),
    surfaceContainerLowest = Color(0xFFFEFDFF),
    surfaceContainerLow = Color(0xFFF2F3FC),
    surfaceContainer = Color(0xFFECEDF7),
    surfaceContainerHigh = Color(0xFFE6E8F3),
    surfaceContainerHighest = Color(0xFFE0E2EE),
    surfaceVariant = Color(0xFFE0E2EE),
    onSurfaceVariant = Color(0xFF424653),
    outline = Color(0xFF707483),
    outlineVariant = Color(0xFFC4C6D4),
    inversePrimary = Color(0xFFB2C5FF)
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFB2C5FF),
    onPrimary = Color(0xFF062B70),
    primaryContainer = Color(0xFF233F86),
    onPrimaryContainer = Color(0xFFDCE2FF),
    secondary = Color(0xFFBAC6E5),
    onSecondary = Color(0xFF24304A),
    secondaryContainer = Color(0xFF394561),
    onSecondaryContainer = Color(0xFFDCE3F9),
    tertiary = Color(0xFFE8B5F0),
    onTertiary = Color(0xFF43204B),
    tertiaryContainer = Color(0xFF5C3264),
    onTertiaryContainer = Color(0xFFF9D8FF),
    surface = Color(0xFF10131B),
    onSurface = Color(0xFFE3E5F1),
    background = Color(0xFF10131B),
    onBackground = Color(0xFFE3E5F1),
    surfaceContainerLowest = Color(0xFF0C0E15),
    surfaceContainerLow = Color(0xFF191C25),
    surfaceContainer = Color(0xFF1E212A),
    surfaceContainerHigh = Color(0xFF282C36),
    surfaceContainerHighest = Color(0xFF333741),
    surfaceVariant = Color(0xFF333741),
    onSurfaceVariant = Color(0xFFC4C6D4),
    outline = Color(0xFF9094A3),
    outlineVariant = Color(0xFF434755),
    inversePrimary = Color(0xFF3456A5)
)

// MotionScheme is internal in Material 3 1.4. Mirror AndroidX ExpressiveMotionTokens.
object ExpressiveMotion {
    fun <T> fastSpatial() = spring<T>(dampingRatio = 0.6f, stiffness = 800f)
    fun <T> spatial() = spring<T>(dampingRatio = 0.8f, stiffness = 380f)
    fun <T> effects() = spring<T>(dampingRatio = 1f, stiffness = 1600f)
}

private val GravityType = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold)
    )
}

private val GravityShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

fun groupedShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val top = if (first) 20.dp else 4.dp
    val bottom = if (last) 20.dp else 4.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

fun buildSurfaceTokens(
    isDark: Boolean,
    material: SurfaceMaterialPreference,
    colors: ColorScheme = if (isDark) DarkColors else LightColors
): AntigravitySurfaceTokens = with(colors) {
    val opacity = if (material == SurfaceMaterialPreference.FROSTED_TRANSLUCENT) 0.94f else 1f
    AntigravitySurfaceTokens(
        isDark = isDark, material = material, canvasBackground = surface,
        cardSurface = surfaceContainerLow.copy(alpha = opacity), cardBorder = outlineVariant,
        subtleFill = surfaceContainer, elevatedSurface = surfaceContainerHigh,
        pillSurface = surfaceContainerHigh.copy(alpha = opacity), pillBorder = outlineVariant,
        navContainerBg = surfaceContainerHigh.copy(alpha = opacity), navContainerBorder = outlineVariant,
        navHighlightPillBg = secondaryContainer, navHighlightPillBorder = Color.Transparent,
        navActiveContent = onSecondaryContainer, navInactiveContent = onSurfaceVariant,
        composerSurface = surfaceContainerHigh.copy(alpha = opacity), composerBorder = outlineVariant,
        userBubbleBg = primaryContainer, userBubbleBorder = Color.Transparent,
        accentText = primary, accentColor = primary, accentSubtleBg = primaryContainer,
        accentSolidFill = primary, accentSolidContent = onPrimary,
        primaryActionBg = primary, primaryActionContent = onPrimary,
        listBackground = surface, primaryText = onSurface,
        secondaryText = onSurfaceVariant, tertiaryText = onSurfaceVariant
    )
}
@Composable
fun AntigravityTheme(
    appearanceMode: AppAppearanceMode,
    surfaceMaterial: SurfaceMaterialPreference,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearanceMode) {
        AppAppearanceMode.SYSTEM -> systemDark
        AppAppearanceMode.LIGHT -> false
        AppAppearanceMode.DARK -> true
    }
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= 31 && dynamicColor ->
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        isDark -> DarkColors
        else -> LightColors
    }
    val tokens = buildSurfaceTokens(isDark, surfaceMaterial, colorScheme)

    CompositionLocalProvider(LocalSurfaceTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = GravityType,
            shapes = GravityShapes,
            content = content
        )
    }
}

@Composable
fun AmbientCanvasBackground(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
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
                style = MaterialTheme.typography.titleMedium,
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
