package com.antigravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.ApprovalDecision
import com.antigravity.remote.model.ApprovalRequestItem
import com.antigravity.remote.model.SlashCommandDefinition
import com.antigravity.remote.model.TokenNumberFormatter
import com.antigravity.remote.model.ToolCallItem
import com.antigravity.remote.model.ToolExecutionStatus
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun ThinkingStatusCard(
    isActive: Boolean,
    startedAtMs: Long?,
    finalDurationSeconds: Double?,
    hasThinkingContent: Boolean = true,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    var nowMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isActive, startedAtMs) {
        if (isActive && startedAtMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(500L)
            }
        }
    }

    val titleText = when {
        isActive && !hasThinkingContent -> {
            val elapsedSec = if (startedAtMs != null) ((nowMs - startedAtMs) / 1000L).coerceAtLeast(0L) else 0L
            if (elapsedSec >= 1L) "Working · $elapsedSec 秒" else "Working…"
        }
        isActive && startedAtMs != null -> {
            val elapsedSec = ((nowMs - startedAtMs) / 1000L).coerceAtLeast(0L)
            if (elapsedSec >= 1L) "正在思考 · $elapsedSec 秒" else "正在思考…"
        }
        isActive -> "正在思考…"
        finalDurationSeconds != null -> {
            val sec = finalDurationSeconds.roundToInt().coerceAtLeast(1)
            "已完成思考 · $sec 秒"
        }
        else -> "已完成思考"
    }

    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (isActive) AntigravityColors.BrandBlue.copy(alpha = 0.08f) else tokens.subtleFill
            )
            .border(
                width = 0.6.dp,
                color = if (isActive) AntigravityColors.BrandBlue.copy(alpha = 0.24f) else tokens.cardBorder,
                shape = shape
            )
            .padding(horizontal = 12.dp, vertical = 8.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (isActive) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 2.dp,
                color = AntigravityColors.BrandBlue
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = AntigravityColors.BrandBlue,
                modifier = Modifier.size(14.dp)
            )
        }

        Text(
            text = titleText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = if (isActive) tokens.primaryText else tokens.secondaryText
        )
    }
}

/** 上下文已压缩 / 正在压缩 系统分割节点 */
@Composable
fun CompactionStatusBanner(
    title: String,
    isCompacting: Boolean,
    beforeTokens: Long? = null,
    afterTokens: Long? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val detailText = if (!isCompacting && beforeTokens != null && beforeTokens > 0L && afterTokens != null && afterTokens > 0L) {
        "${TokenNumberFormatter.chinese(beforeTokens)} → ${TokenNumberFormatter.chinese(afterTokens)}"
    } else null

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .background(tokens.cardBorder)
                .padding(vertical = 0.4.dp)
        )
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    if (isCompacting) AntigravityColors.BrandBlue.copy(alpha = 0.12f)
                    else AntigravityColors.OnlineGreen.copy(alpha = 0.12f)
                )
                .padding(horizontal = 12.dp, vertical = 5.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isCompacting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.8.dp,
                    color = AntigravityColors.BrandBlue
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.CloseFullscreen,
                    contentDescription = null,
                    tint = AntigravityColors.OnlineGreen,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isCompacting) AntigravityColors.BrandBlue else AntigravityColors.OnlineGreen
            )
            if (detailText != null) {
                Text(
                    text = detailText,
                    fontSize = 11.5.sp,
                    color = tokens.secondaryText
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .background(tokens.cardBorder)
                .padding(vertical = 0.4.dp)
        )
    }
}

@Composable
fun ToolCallStatusCard(
    tool: ToolCallItem,
    isMessageStreaming: Boolean,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val effectivelyRunning = tool.status == ToolExecutionStatus.RUNNING && isMessageStreaming
    val effectiveStatus = if (tool.status == ToolExecutionStatus.RUNNING && !isMessageStreaming) {
        ToolExecutionStatus.COMPLETED
    } else tool.status

    val statusColor = when (effectiveStatus) {
        ToolExecutionStatus.RUNNING -> AntigravityColors.BrandBlue
        ToolExecutionStatus.COMPLETED -> AntigravityColors.OnlineGreen
        ToolExecutionStatus.FAILED, ToolExecutionStatus.REJECTED -> AntigravityColors.DangerRed
        ToolExecutionStatus.AWAITING_APPROVAL -> AntigravityColors.WarningAmber
    }

    val statusLineText = remember(tool.name, tool.summary, effectiveStatus, effectivelyRunning) {
        val target = tool.summary.substringAfter(" · ", "").trim().ifEmpty { null }
        when {
            effectiveStatus == ToolExecutionStatus.FAILED -> "执行失败 · ${tool.summary}"
            effectiveStatus == ToolExecutionStatus.REJECTED -> "已拒绝 · ${tool.summary}"
            effectiveStatus == ToolExecutionStatus.AWAITING_APPROVAL -> "等待确认 · ${tool.summary}"
            else -> {
                val lowName = tool.name.lowercase()
                val summary = tool.summary
                when {
                    lowName == "read_file" || summary.contains("代码阅读") || summary.contains("读取") ->
                        if (target != null) (if (effectivelyRunning) "正在阅读 · $target" else "已阅读 · $target")
                        else (if (effectivelyRunning) "正在阅读代码…" else "已阅读代码")
                    lowName == "edit_file" || lowName == "write_file" || summary.contains("代码编写") || summary.contains("修改") ->
                        if (target != null) (if (effectivelyRunning) "正在编辑 · $target" else "已编辑 · $target")
                        else (if (effectivelyRunning) "正在编辑代码…" else "已编辑代码")
                    lowName == "run_command" || summary.contains("终端") ->
                        if (effectivelyRunning) "正在执行终端命令…" else "已执行终端命令"
                    lowName == "grep_search" || summary.contains("代码检索") ->
                        if (effectivelyRunning) "正在检索代码…" else "已检索代码"
                    lowName == "find_by_name" || summary.contains("文件检索") ->
                        if (effectivelyRunning) "正在检索文件…" else "已检索文件"
                    lowName == "list_dir" || summary.contains("目录") ->
                        if (effectivelyRunning) "正在浏览目录…" else "已浏览目录"
                    lowName == "search_web" || summary.contains("联网") ->
                        if (effectivelyRunning) "正在联网检索…" else "已联网检索"
                    else -> if (effectivelyRunning) "正在${summary}…" else "已完成 · $summary"
                }
            }
        }
    }

    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.subtleFill)
            .border(0.6.dp, tokens.cardBorder, shape)
            .padding(horizontal = 12.dp, vertical = 8.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (effectivelyRunning) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 2.dp,
                color = AntigravityColors.BrandBlue
            )
        } else {
            val icon = when (effectiveStatus) {
                ToolExecutionStatus.COMPLETED -> Icons.Rounded.CheckCircle
                ToolExecutionStatus.FAILED -> Icons.Rounded.Cancel
                ToolExecutionStatus.AWAITING_APPROVAL -> Icons.Rounded.PanTool
                ToolExecutionStatus.REJECTED -> Icons.Rounded.Block
                ToolExecutionStatus.RUNNING -> Icons.Rounded.CheckCircle
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(14.dp)
            )
        }

        Text(
            text = statusLineText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = if (effectivelyRunning) tokens.primaryText else tokens.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (!effectivelyRunning) {
            tool.durationText?.let { dur ->
                Text(
                    text = dur,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = tokens.tertiaryText
                )
            }
        }
    }
}

@Composable
fun ApprovalActionCard(
    approval: ApprovalRequestItem,
    onDecide: (ApprovalDecision) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AntigravityColors.WarningAmber.copy(alpha = 0.09f))
            .border(0.75.dp, AntigravityColors.WarningAmber.copy(alpha = 0.32f), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = AntigravityColors.WarningAmber,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = approval.title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.weight(1f)
            )
            approval.decision?.let { dec ->
                val decLabel = when (dec) {
                    ApprovalDecision.ALLOW_ONCE -> "已允许本次"
                    ApprovalDecision.ALLOW_ALWAYS -> "已始终允许"
                    ApprovalDecision.DENY -> "已拒绝"
                }
                Text(
                    text = decLabel,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (dec == ApprovalDecision.DENY) AntigravityColors.DangerRed else AntigravityColors.OnlineGreen
                )
            }
        }

        if (approval.detail.isNotEmpty()) {
            Text(
                text = approval.detail,
                fontSize = 13.sp,
                color = tokens.secondaryText
            )
        }

        if (!approval.commandOrPath.isNullOrEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.subtleFill)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = approval.commandOrPath,
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = tokens.primaryText
                )
            }
        }

        if (approval.decision == null) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onDecide(ApprovalDecision.DENY) },
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AntigravityColors.DangerRed),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("拒绝", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                FilledTonalButton(
                    onClick = { onDecide(ApprovalDecision.ALLOW_ALWAYS) },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("始终允许", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                Button(
                    onClick = { onDecide(ApprovalDecision.ALLOW_ONCE) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AntigravityColors.BrandBlue,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("允许本次", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** `/` 快捷指令 Material 3 胶囊浮盘 */
@Composable
fun SlashCommandDeck(
    onSelect: (SlashCommandDefinition) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(SlashCommandDefinition.builtIn, key = { it.id }) { item ->
            Row(
                modifier = Modifier
                    .shadow(elevation = if (tokens.isDark) 4.dp else 2.dp, shape = CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(tokens.pillSurface)
                    .border(0.75.dp, tokens.pillBorder, CircleShape)
                    .clickable { onSelect(item) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(
                    imageVector = slashIcon(item.iconKey),
                    contentDescription = null,
                    tint = AntigravityColors.BrandBlue,
                    modifier = Modifier.size(15.dp)
                )
                Column {
                    Text(
                        text = item.command.trim(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = tokens.primaryText
                    )
                    Text(
                        text = item.title,
                        fontSize = 11.sp,
                        color = tokens.secondaryText
                    )
                }
            }
        }
    }
}

private fun slashIcon(key: String): ImageVector = when (key) {
    "plan" -> Icons.AutoMirrored.Rounded.FormatListBulleted
    "goal" -> Icons.Rounded.Flag
    "boost" -> Icons.Rounded.AutoAwesome
    "grill" -> Icons.Rounded.ChatBubbleOutline
    "schedule" -> Icons.Rounded.Schedule
    "teamwork" -> Icons.Rounded.Groups
    "compact" -> Icons.Rounded.CloseFullscreen
    "learn" -> Icons.Rounded.Bookmark
    else -> Icons.Rounded.AutoAwesome
}
