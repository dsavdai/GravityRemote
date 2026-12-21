package com.antigravity.remote.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.ConversationTelemetry
import com.antigravity.remote.model.StudioOverview
import com.antigravity.remote.model.TokenNumberFormatter
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 上下文窗口、提示词缓存与吞吐速率遥测底部弹窗（对应 iOS ContextTelemetrySheet）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextTelemetrySheet(
    telemetry: ConversationTelemetry?,
    studioOverview: StudioOverview?,
    onCompact: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.canvasBackground,
        contentColor = tokens.primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.width(56.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = "上下文与性能指标",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.primaryText
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("完成", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (telemetry != null) {
                    ContextCard(telemetry, onCompact = onCompact, onDismiss = onDismiss)
                    CacheCard(telemetry)
                    ThroughputCard(telemetry)
                } else if (studioOverview != null) {
                    GlobalSummaryCard(studioOverview)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 36.dp, bottom = 24.dp, start = 20.dp, end = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = tokens.secondaryText,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "暂无上下文与速率数据",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.primaryText
                        )
                        Text(
                            text = "向会话发送消息或连接桌面主机后，此处将实时显示上下文窗口占用、缓存命中率与输出速率。",
                            fontSize = 13.sp,
                            color = tokens.secondaryText,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextCard(
    tel: ConversationTelemetry,
    onCompact: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val ctx = tel.context ?: return
    val tokens = LocalSurfaceTokens.current
    val pct = (ctx.usedFraction * 100.0).roundToInt()
    val barTint = when {
        ctx.usedFraction >= 0.90 -> AntigravityColors.DangerRed
        ctx.usedFraction >= 0.75 -> AntigravityColors.WarningAmber
        else -> AntigravityColors.BrandBlue
    }
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .border(0.7.dp, tokens.cardBorder, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Compress,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "上下文窗口占用",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            if (ctx.isCompacting) {
                Text(
                    text = "正在压缩…",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .clip(CircleShape)
                        .background(AntigravityColors.BrandBlue.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            } else if (ctx.compacted || ctx.compactionCount > 0) {
                val badge = if (ctx.compactionCount > 1) "已压缩 ×${ctx.compactionCount}" else "已压缩"
                Text(
                    text = badge,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AntigravityColors.OnlineGreen,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .clip(CircleShape)
                        .background(AntigravityColors.OnlineGreen.copy(alpha = 0.13f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Text(
                text = "$pct%",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = barTint
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(tokens.subtleFill)
        ) {
            val fillFrac = ctx.usedFraction.toFloat().coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth(max(0.02f, fillFrac))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barTint)
            )
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "已用 ${TokenNumberFormatter.chinese(ctx.usedTokens)}",
                fontSize = 12.sp,
                color = tokens.secondaryText
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "剩余 ${TokenNumberFormatter.chinese(ctx.remainingTokens)} / ${TokenNumberFormatter.chinese(ctx.maxTokens)}",
                fontSize = 12.sp,
                color = tokens.secondaryText
            )
        }

        if (ctx.breakdown.isNotEmpty()) {
            HorizontalDivider(color = tokens.cardBorder)
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                ctx.breakdown.take(6).forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = item.label,
                            fontSize = 12.sp,
                            color = tokens.primaryText,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = TokenNumberFormatter.chinese(item.tokens),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = tokens.secondaryText
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f%%", item.share * 100.0),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = tokens.tertiaryText,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(44.dp)
                        )
                    }
                }
            }
        }

        if (onCompact != null) {
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onCompact()
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloseFullscreen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "填入 /compact 压缩上下文",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun CacheCard(tel: ConversationTelemetry) {
    val tokens = LocalSurfaceTokens.current
    val hitText = tel.cache.hitRate?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "—"
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .border(0.7.dp, tokens.cardBorder, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "提示词缓存",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = hitText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AntigravityColors.OnlineGreen
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("缓存命中读取", TokenNumberFormatter.chinese(tel.cache.cacheReadTokens), Modifier.weight(1f))
            MetricBox("未缓存输入", TokenNumberFormatter.chinese(tel.cache.uncachedInputTokens), Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("响应输出", TokenNumberFormatter.chinese(tel.cache.responseOutputTokens), Modifier.weight(1f))
            MetricBox("思考输出", TokenNumberFormatter.chinese(tel.cache.thinkingOutputTokens), Modifier.weight(1f))
        }
    }
}

@Composable
private fun ThroughputCard(tel: ConversationTelemetry) {
    val tokens = LocalSurfaceTokens.current
    val avgText = tel.throughput.avgTps?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "—"
    val latestText = tel.throughput.latestTps?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "—"
    val peakText = tel.throughput.peakTps?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "—"
    val ttftText = tel.throughput.avgTtftSeconds?.let { String.format(Locale.US, "%.2f 秒", it) } ?: "—"
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .border(0.7.dp, tokens.cardBorder, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Speed,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "模型吞吐速率",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${tel.requests} 次请求",
                fontSize = 12.sp,
                color = tokens.secondaryText
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("平均速率", avgText, Modifier.weight(1f))
            MetricBox("最近一次", latestText, Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("峰值速率", peakText, Modifier.weight(1f))
            MetricBox("平均首字延迟", ttftText, Modifier.weight(1f))
        }

        val recent = tel.throughput.recentTps.takeLast(24)
        if (recent.isNotEmpty()) {
            val maxTps = max(1.0, recent.maxOrNull() ?: 1.0)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .padding(top = 4.dp)
                    .clipToBounds()
            ) {
                val n = recent.size
                val gap = if (n > 14) 3.dp.toPx() else 6.dp.toPx()
                val rawBarW = if (n > 0) (size.width - gap * max(0, n - 1)) / n else 0f
                val barW = rawBarW.coerceIn(2.dp.toPx(), 24.dp.toPx())
                val totalDrawW = barW * n + gap * max(0, n - 1)
                val startX = max(0f, (size.width - totalDrawW) * 0.5f)
                recent.forEachIndexed { idx, v ->
                    val frac = (v / maxTps).toFloat().coerceIn(0.05f, 1f)
                    val barH = size.height * frac
                    val x = startX + idx * (barW + gap)
                    val y = size.height - barH
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(AntigravityColors.BrandBlue, AntigravityColors.BrandBlue.copy(alpha = 0.65f))
                        ),
                        topLeft = Offset(x, y),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                }
            }
        }
    }
}

@Composable
private fun GlobalSummaryCard(overview: StudioOverview) {
    val tokens = LocalSurfaceTokens.current
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .border(0.7.dp, tokens.cardBorder, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "工作台缓存与用量概览",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = if (overview.totalInput > 0) String.format(Locale.US, "%.1f%% 命中", overview.cacheHitRate) else "—",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AntigravityColors.OnlineGreen
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("总输入 Token", TokenNumberFormatter.chinese(overview.totalInput), Modifier.weight(1f))
            MetricBox("缓存读取", TokenNumberFormatter.chinese(overview.cacheReadTokens), Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("总调用次数", "%,d".format(overview.calls), Modifier.weight(1f))
            MetricBox("会话总计", "%,d".format(overview.sessions), Modifier.weight(1f))
        }
    }
}

@Composable
private fun MetricBox(title: String, value: String, modifier: Modifier = Modifier) {
    val tokens = LocalSurfaceTokens.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(tokens.subtleFill)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = title,
            fontSize = 11.sp,
            color = tokens.secondaryText
        )
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = tokens.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
