package com.antigravity.remote.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.heightIn
import com.antigravity.remote.ui.theme.ExpressiveMotion
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.SemanticBlue
import com.antigravity.remote.ui.theme.SemanticAmber
import com.antigravity.remote.ui.theme.SemanticBadgeTone
import com.antigravity.remote.ui.theme.SemanticGreen
import com.antigravity.remote.ui.theme.StatusBadgePill
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter


@Composable
fun WeChatStyleConversationRow(
    conversation: RemoteConversation,
    projectName: String? = null,
    isRunningOverride: Boolean? = null,
    needsAttentionOverride: Boolean? = null,
    showProjectBadge: Boolean = true,
    containerColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val isActive = isRunningOverride ?: conversation.runState.isActive
    val needsDecision = conversation.needsDecision
    val showUnread = (needsAttentionOverride ?: conversation.needsAttention) && !needsDecision
    val isStandby = !isActive && !needsDecision && conversation.isStandby
    val resolvedProjectName = projectName?.takeIf { it.isNotBlank() } ?: conversation.projectDisplayName
    val rowBg by animateColorAsState(
        containerColor ?: tokens.cardSurface, ExpressiveMotion.effects(), label = "conversation"
    )

    val shouldShowProjectMeta = showProjectBadge && !conversation.isGlobalProject
    val hasStatusPill = needsDecision || showUnread || isActive || isStandby
    val shouldShowMetaRow = shouldShowProjectMeta || hasStatusPill

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp).background(rowBg)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 第一行：按主次优先级显示状态指示点 + 标题（最多 2 行） + 置顶/星标微标 + 相对/简短时间
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {

            Text(
                text = conversation.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (needsDecision || showUnread || isActive || conversation.isPinned) {
                    FontWeight.SemiBold
                } else {
                    FontWeight.Medium
                },
                color = tokens.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(top = 2.dp)
            ) {
                if (conversation.isPinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = "已置顶",
                        tint = tokens.accentText.copy(alpha = 0.85f),
                        modifier = Modifier.size(12.dp)
                    )
                }
                if (conversation.isStarred) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = "已星标",
                        tint = AntigravityColors.WarningAmber,
                        modifier = Modifier.size(13.dp)
                    )
                }
                conversation.updatedEpochMs?.let { epochMs ->
                    Text(
                        text = formatCompactRelativeTime(epochMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.tertiaryText,
                        maxLines = 1
                    )
                }
            }
        }

        // 第二微行：高优先级状态微胶囊（待决策/未查看/运行中/待命） + 克制项目工作区名
        if (shouldShowMetaRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (hasStatusPill) {
                    val (status, tone) = when {
                        needsDecision -> "???" to SemanticBadgeTone.DANGER
                        showUnread -> "??" to SemanticBadgeTone.INFO
                        isActive -> "???" to SemanticBadgeTone.SUCCESS
                        else -> "??" to SemanticBadgeTone.WARNING
                    }
                    StatusBadgePill(
                        text = status,
                        tone = tone,
                        showPulseDot = isActive && !needsDecision && !showUnread,
                        modifier = Modifier.semantics {
                            conversation.attentionLabel?.let { stateDescription = it }
                        }
                    )
                }
                if (shouldShowProjectMeta) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        AgyGlyph(
                            kind = AgyIconKind.WORKSPACE_FOLDER,
                            size = 11.5.dp,
                            tint = tokens.tertiaryText,
                            strokeWidth = 1.7f
                        )
                        Text(
                            text = resolvedProjectName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = tokens.tertiaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** 供项目详情页使用的紧凑卡片行别名 */
@Composable
fun ConversationRow(
    conversation: RemoteConversation,
    isRunning: Boolean,
    projectName: String,
    needsAttention: Boolean? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    WeChatStyleConversationRow(
        conversation = conversation,
        projectName = projectName,
        isRunningOverride = isRunning,
        needsAttentionOverride = needsAttention,
        showProjectBadge = false,
        containerColor = tokens.cardSurface,
        modifier = modifier
    )
}

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val mdFmt = DateTimeFormatter.ofPattern("M/d")

private fun formatCompactRelativeTime(epochMs: Long): String {
    val nowMs = System.currentTimeMillis()
    val diffSec = ((nowMs - epochMs) / 1000L).coerceAtLeast(0L)
    if (diffSec < 60L) return "刚刚"
    if (diffSec < 3600L) return "${diffSec / 60L}分钟前"
    val zone = ZoneId.systemDefault()
    val zdt = Instant.ofEpochMilli(epochMs).atZone(zone)
    val today = LocalDate.now(zone)
    val date = zdt.toLocalDate()
    return when {
        date == today -> zdt.format(timeFmt)
        date == today.minusDays(1) -> "昨天"
        else -> zdt.format(mdFmt)
    }
}
