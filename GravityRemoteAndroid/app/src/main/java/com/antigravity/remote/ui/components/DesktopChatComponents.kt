package com.antigravity.remote.ui.components

import android.content.ClipData
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.ApprovalDecision
import com.antigravity.remote.model.ArtifactItem
import com.antigravity.remote.model.ChatMessage
import com.antigravity.remote.model.ChatRole
import com.antigravity.remote.model.ChatTimelineSegment
import com.antigravity.remote.model.MessageDeliveryStatus
import com.antigravity.remote.model.PlanChecklistItem
import com.antigravity.remote.model.ToolCallItem
import com.antigravity.remote.model.ToolExecutionStatus
import com.antigravity.remote.model.TurnDiffSummary
import com.antigravity.remote.model.UserMediaItem
import com.antigravity.remote.ui.markdown.FileChipBadge
import com.antigravity.remote.ui.markdown.FilePreviewTarget
import com.antigravity.remote.ui.markdown.FileReferenceCodec
import com.antigravity.remote.ui.markdown.FileTypeMicroIcon
import com.antigravity.remote.ui.markdown.MarkdownRenderView
import com.antigravity.remote.ui.markdown.MarkdownTextTone
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.ExpressiveMotion
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 桌面级对话时间线统一组件库（1:1 对齐 iOS DesktopChatComponents）
 */

@Composable
fun LivePulseDot(
    color: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "live_pulse")
    val scale by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val haloAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Box(
        modifier = modifier.size(size * 2.1f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size * 1.9f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(color.copy(alpha = haloAlpha * 0.34f))
        )
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
fun DesktopTimeSeparatorRow(epochMs: Long, modifier: Modifier = Modifier) {
    val tokens = LocalSurfaceTokens.current
    val label = remember(epochMs) { formatTimeSeparator(epochMs) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = tokens.tertiaryText,
            modifier = Modifier
                .clip(CircleShape)
                .background(tokens.subtleFill)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun DesktopTurnView(
    message: ChatMessage,
    conversationId: String,
    isConversationRunning: Boolean,
    showCodeLineNumbers: Boolean,
    loadMediaData: suspend (String) -> ByteArray?,
    onDecideApproval: (String, ApprovalDecision) -> Unit,
    onQuestion: QuestionAction? = null,
    onOpenArtifact: (ArtifactItem) -> Unit,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenTurnDiff: (TurnDiffSummary, String?) -> Unit,
    onOpenStepDiff: (ToolCallItem) -> Unit,
    onOpenMedia: (String, String?) -> Unit,
    onOpenSubagent: (String, String) -> Unit,
    onRetryUserMessage: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    alwaysExpandThinking: Boolean = false
) {
    when (message.role) {
        ChatRole.SYSTEM -> {
            CompactionStatusBanner(
                title = message.content.ifBlank { if (message.isStreaming) "正在压缩上下文…" else "上下文已压缩" },
                isCompacting = message.isStreaming,
                beforeTokens = message.compactionBeforeTokens,
                afterTokens = message.compactionAfterTokens,
                modifier = modifier
            )
        }

        ChatRole.USER -> {
            DesktopUserMessageRow(
                message = message,
                loadMediaData = loadMediaData,
                onOpenFile = onOpenFile,
                onOpenMedia = onOpenMedia,
                onRetry = onRetryUserMessage,
                modifier = modifier
            )
        }

        ChatRole.ASSISTANT -> {
            DesktopAssistantTurnView(
                alwaysExpandThinking = alwaysExpandThinking,
                message = message,
                isConversationRunning = isConversationRunning,
                showCodeLineNumbers = showCodeLineNumbers,
                loadMediaData = loadMediaData,
                onDecideApproval = onDecideApproval,
                onQuestion = onQuestion,
                onOpenArtifact = onOpenArtifact,
                onOpenFile = onOpenFile,
                onOpenTurnDiff = onOpenTurnDiff,
                onOpenStepDiff = onOpenStepDiff,
                onOpenMedia = onOpenMedia,
                onOpenSubagent = onOpenSubagent,
                modifier = modifier
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopUserMessageRow(
    message: ChatMessage,
    loadMediaData: suspend (String) -> ByteArray?,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenMedia: (String, String?) -> Unit,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val clipboard = LocalClipboard.current.nativeClipboard
    var showMenu by remember { mutableStateOf(false) }

    val imageMedia = remember(message.media) { message.media.filter { it.isImage } }
    val fileMedia = remember(message.media) { message.media.filterNot { it.isImage } }
    val isLongText = remember(message.content) {
        message.content.length > 260 || message.content.count { it == '\n' } >= 7
    }
    var expandedLongText by remember(message.id) { mutableStateOf(false) }

    val bubbleBg = tokens.userBubbleBg

    val bubbleShape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 图片缩略图横排
        if (imageMedia.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                imageMedia.forEach { item ->
                    UserMediaThumbnailTile(
                        item = item,
                        loadMediaData = loadMediaData,
                        onClick = { onOpenMedia(item.uri, item.description) }
                    )
                }
            }
        }

        // 非图片文件附件胶囊横排
        if (fileMedia.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                fileMedia.forEach { item ->
                    val name = item.description?.takeIf { it.isNotBlank() }
                        ?: FileReferenceCodec.parseFileURI(item.uri).fileName
                    FileChipBadge(
                        fileName = name,
                        compact = true,
                        onClick = if (!item.uri.startsWith("pending://")) {
                            { onOpenFile(FilePreviewTarget(uri = item.uri, displayName = name)) }
                        } else null
                    )
                }
            }
        }

        // 状态指示 + 气泡主体（解耦判断：纯图/纯文件消息失败时也能显示状态与重发！）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 发送状态 / 失败重发图标
            when (message.deliveryStatus) {
                MessageDeliveryStatus.FAILED -> {
                    Row(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(CircleShape)
                            .background(AntigravityColors.DangerRed.copy(alpha = 0.12f))
                            .heightIn(min = 48.dp).clickable(enabled = onRetry != null) { onRetry?.invoke() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "重新发送",
                            tint = AntigravityColors.DangerRed,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "重发",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AntigravityColors.DangerRed
                        )
                    }
                }

                MessageDeliveryStatus.SENDING -> {
                    LivePulseDot(
                        color = MaterialTheme.colorScheme.primary,
                        size = 5.5.dp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }

                MessageDeliveryStatus.QUEUED -> {
                    Text(
                        text = "已排队",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                else -> Unit
            }

            if (message.content.isNotEmpty()) {
                val anchor = remember { MenuPressAnchor() }
                Box {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 310.dp)
                            .clip(bubbleShape)
                            .background(bubbleBg)
                            .then(anchor.observer)
                            .combinedClickable(
                                onClick = { showMenu = true },
                                onLongClickLabel = "消息选项",
                                onLongClick = { showMenu = true }
                            )
                            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = if (isLongText && !expandedLongText) 7 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isLongText) {
                            Text(
                                text = if (expandedLongText) "收起" else "展开全文",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.heightIn(min = 48.dp).clickable { expandedLongText = !expandedLongText }
                            )
                        }
                    }

                    PressMenu(
                        anchor = anchor,
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        ExpressiveMenuItem(
                            text = { Text("复制内容") },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                clipboard.setPrimaryClip(ClipData.newPlainText(null, message.content))
                            }
                        )
                        if (message.deliveryStatus == MessageDeliveryStatus.FAILED && onRetry != null) {
                            ExpressiveMenuItem(
                                text = { Text("重新发送") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onRetry()
                                }
                            )
                        }
                    }
                }
            }
        }

        // 用户发送/排队时间戳
        val userTimeLabel = remember(message.createdAt, message.queuedAt, message.deliveryStatus) {
            val ts = if (message.deliveryStatus == MessageDeliveryStatus.QUEUED) {
                message.queuedAt ?: message.createdAt
            } else message.createdAt
            if (ts > 1_000_000L) {
                val hhmm = formatClockTime(ts)
                if (message.deliveryStatus == MessageDeliveryStatus.QUEUED) "排队于 $hhmm" else hhmm
            } else ""
        }
        if (userTimeLabel.isNotEmpty()) {
            Text(
                text = userTimeLabel,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                color = tokens.tertiaryText,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
    }
}

@Composable
private fun UserMediaThumbnailTile(
    item: UserMediaItem,
    loadMediaData: suspend (String) -> ByteArray?,
    onClick: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    var bitmap by remember(item.uri) { mutableStateOf<ImageBitmap?>(ImageDecodeCache.getCached(item.uri, 1080)) }

    LaunchedEffect(item.uri) {
        if (bitmap != null) return@LaunchedEffect
        val bytes = loadMediaData(item.uri)
        if (bytes != null && bytes.isNotEmpty()) {
            bitmap = ImageDecodeCache.decodeDownsampled(item.uri, bytes, maxDimensionPx = 1080)
        }
    }

    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(shape)
            .background(tokens.subtleFill)
            .border(0.75.dp, tokens.cardBorder, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = item.description ?: "图片附件",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

// MARK: - 独立外显「执行计划」目标卡

@Composable
fun DesktopPlanStepsCard(
    items: List<PlanChecklistItem>,
    isRunning: Boolean,
    activePulseStepIndex: Int? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val total = items.size
    val doneCount = items.count { it.status == "done" }
    val allCompleted = total > 0 && doneCount == total
    val activeStep = items.firstOrNull { it.status == "in_progress" }

    // 默认展开（支持用户点击标题手动收起，不再在完成后自动折叠）
    var isExpanded by remember(items.firstOrNull()?.title) { mutableStateOf(true) }
    val effectiveExpanded = isExpanded

    val rawFraction = if (total == 0) 0f else {
        val weighted = items.sumOf {
            when (it.status) {
                "done" -> 1.0
                "in_progress" -> if (isRunning) 0.35 else 0.25
                else -> 0.0
            }
        }
        (weighted / total.toDouble()).toFloat().coerceIn(0f, 1f)
    }
    val progress by animateFloatAsState(
        targetValue = rawFraction,
        animationSpec = ExpressiveMotion.effects(),
        label = "plan_progress"
    )
    val chevronRot by animateFloatAsState(
        targetValue = if (effectiveExpanded) 90f else 0f,
        animationSpec = ExpressiveMotion.fastSpatial(),
        label = "plan_chevron"
    )

    val cardBg = MaterialTheme.colorScheme.surfaceContainer
    val shape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = modifier
            .fillMaxWidth()

            .clip(shape)
            .background(cardBg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth().heightIn(min = 48.dp)
                .semantics { stateDescription = if (effectiveExpanded) "已展开" else "已折叠" }
                .clickable {
                    isExpanded = !isExpanded
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        (if (allCompleted) tokens.successText else tokens.accentColor)
                            .copy(alpha = 0.14f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.TaskAlt,
                    contentDescription = null,
                    tint = if (allCompleted) tokens.successText else tokens.accentColor,
                    modifier = Modifier.size(15.dp)
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = if (allCompleted) "执行计划已完成" else "执行计划",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.primaryText
                )
                if (!effectiveExpanded && activeStep != null) {
                    Text(
                        text = activeStep.title,
                        fontSize = 11.5.sp,
                        color = tokens.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = "$doneCount/$total",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = if (allCompleted) tokens.successText else tokens.accentColor,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        (if (allCompleted) tokens.successText else tokens.accentColor)
                            .copy(alpha = 0.12f)
                    )
                    .padding(horizontal = 8.dp, vertical = 2.5.dp)
            )

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronRot)
            )
        }

        // 3.5dp 动画进度条
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(tokens.subtleFill)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (allCompleted) tokens.successText else tokens.accentColor)
            )
        }

        AnimatedVisibility(
            visible = effectiveExpanded,
            enter = fadeIn(ExpressiveMotion.effects()) + expandVertically(animationSpec = ExpressiveMotion.spatial()),
            exit = fadeOut(ExpressiveMotion.effects()) + shrinkVertically(animationSpec = ExpressiveMotion.spatial())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items.forEachIndexed { idx, step ->
                    key(step.listKey(idx)) {
                    val isLast = idx == items.lastIndex
                    val isActive = step.status == "in_progress"
                    val isDone = step.status == "done"
                    val isFailed = step.status == "failed"
                    val isSkipped = step.status == "skipped"

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (isActive) tokens.accentColor.copy(alpha = if (tokens.isDark) 0.12f else 0.08f)
                                else Color.Transparent
                            )
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier
                                .width(20.dp)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier.size(18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    isDone -> Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = tokens.successText,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    isActive && isRunning && (activePulseStepIndex == null || activePulseStepIndex == idx) -> LivePulseDot(
                                        color = tokens.accentColor,
                                        size = 6.dp
                                    )
                                    isActive -> Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .border(2.dp, tokens.accentColor, CircleShape)
                                    )
                                    isFailed -> Icon(
                                        imageVector = Icons.Rounded.Cancel,
                                        contentDescription = null,
                                        tint = tokens.dangerText,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    isSkipped -> Icon(
                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = null,
                                        tint = tokens.tertiaryText,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = tokens.tertiaryText,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            if (!isLast) {
                                Box(
                                    modifier = Modifier
                                        .width(1.5.dp)
                                        .weight(1f)
                                        .padding(top = 2.dp)
                                        .background(
                                            if (isDone) tokens.successText.copy(alpha = 0.45f)
                                            else tokens.cardBorder
                                        )
                                )
                            }
                        }

                        Text(
                            text = step.title,
                            fontSize = 13.sp,
                            lineHeight = 18.5.sp,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                isSkipped -> tokens.tertiaryText
                                isDone -> tokens.secondaryText
                                isFailed -> tokens.dangerText
                                else -> tokens.primaryText
                            },
                            textDecoration = if (isSkipped) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f)
                        )

                        if (isActive) {
                            Text(
                                text = "进行中",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.accentColor,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(tokens.accentColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}

// MARK: - 严格时序桌面级助手回复渲染（正文永远原地直出 + 单蓝点仲裁 + 步骤组默认展开）

private sealed interface AssistantRenderBlock {
    data class Question(override val id: String, val tool: ToolCallItem) : AssistantRenderBlock

    val id: String

    data class Text(
        override val id: String,
        val text: String,
        val createdAt: Long?
    ) : AssistantRenderBlock

    data class WorkGroup(
        override val id: String,
        val segments: List<ChatTimelineSegment>,
        val startedAt: Long?,
        val completedAt: Long?,
        val isTailGroup: Boolean
    ) : AssistantRenderBlock

    data class Plan(
        override val id: String,
        val items: List<PlanChecklistItem>
    ) : AssistantRenderBlock

    data class Error(
        override val id: String,
        val text: String
    ) : AssistantRenderBlock
}

private sealed interface ActivePulseTarget {
    data object None : ActivePulseTarget
    data object Placeholder : ActivePulseTarget
    data class Tool(val workGroupId: String, val toolId: String) : ActivePulseTarget
    data class Thinking(val workGroupId: String, val segmentId: String) : ActivePulseTarget
    data class PlanStep(val stepIndex: Int) : ActivePulseTarget
}

@Composable
fun DesktopAssistantTurnView(
    message: ChatMessage,
    isConversationRunning: Boolean,
    showCodeLineNumbers: Boolean,
    loadMediaData: suspend (String) -> ByteArray?,
    onDecideApproval: (String, ApprovalDecision) -> Unit,
    onQuestion: QuestionAction? = null,
    onOpenArtifact: (ArtifactItem) -> Unit,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenTurnDiff: (TurnDiffSummary, String?) -> Unit,
    onOpenStepDiff: (ToolCallItem) -> Unit,
    onOpenMedia: (String, String?) -> Unit,
    onOpenSubagent: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    alwaysExpandThinking: Boolean = false
) {
    val tokens = LocalSurfaceTokens.current
    val isLive = message.isStreaming || isConversationRunning

    val effectivePlanSteps = remember(message.planSteps, message.timelineSegments) {
        if (message.planSteps.isNotEmpty()) {
            message.planSteps
        } else {
            message.timelineSegments.lastOrNull { it.kind == "plan" && !it.planSteps.isNullOrEmpty() }?.planSteps.orEmpty()
        }
    }

    val effectiveSegments = remember(
        message.timelineSegments,
        message.thinking,
        message.toolCalls,
        message.content,
        message.isThinkingActive,
        message.thinkingDurationSeconds,
        message.createdAt,
        message.completedAt,
        isLive
    ) {
        if (message.timelineSegments.isNotEmpty()) {
            // A history refresh may upgrade toolCalls before its matching timeline slot.
            val questions = message.toolCalls.filter { it.askQuestion != null }.associateBy { it.id }
            if (questions.isEmpty()) message.timelineSegments else buildList {
                val missing = questions.toMutableMap()
                for (segment in message.timelineSegments) {
                    val question = segment.tool?.let { missing.remove(it.id) }
                    add(if (question == null) segment else segment.copy(tool = question))
                }
                for (tool in missing.values) {
                    add(ChatTimelineSegment(id = "question-${tool.id}", kind = "tool", tool = tool,
                        stepIndex = tool.stepIndex, createdAt = tool.startedAt))
                }
            }
        } else {
            buildList {
                if (message.thinking.isNotEmpty() || message.isThinkingActive) {
                    add(
                        ChatTimelineSegment(
                            id = "compat-think-${message.id}",
                            kind = "thinking",
                            text = message.thinking,
                            durationSeconds = message.thinkingDurationSeconds,
                            isActive = message.isThinkingActive && isLive,
                            createdAt = message.thinkingStartedAt ?: message.createdAt
                        )
                    )
                }
                message.toolCalls.forEach { t ->
                    add(
                        ChatTimelineSegment(
                            id = "compat-tool-${t.id}",
                            kind = "tool",
                            tool = t,
                            stepIndex = t.stepIndex,
                            createdAt = t.startedAt,
                            completedAt = t.finishedAt
                        )
                    )
                }
                if (message.content.isNotEmpty()) {
                    add(
                        ChatTimelineSegment(
                            id = "compat-text-${message.id}",
                            kind = "text",
                            text = message.content,
                            createdAt = message.completedAt ?: message.createdAt
                        )
                    )
                }
            }
        }
    }

    // 严格按原始时序构建渲染块：所有正文段（text）永远原地直出，严禁吞进任何折叠步骤组！
    val renderBlocks = remember(effectiveSegments, effectivePlanSteps, message.id, message.content, message.completedAt, message.createdAt) {
        val rawBlocks = mutableListOf<AssistantRenderBlock>()
        val workBuffer = mutableListOf<ChatTimelineSegment>()
        var workGroupSeq = 0
        var emittedPlan = false
        var hasAnyTextBlock = false

        fun flushWorkBuffer() {
            if (workBuffer.isEmpty()) return
            val gid = "wg-${workGroupSeq++}-${workBuffer[0].id}"
            val starts = workBuffer.mapNotNull { seg ->
                seg.createdAt?.takeIf { it > 1_000_000L }
                    ?: seg.tool?.startedAt?.takeIf { it > 1_000_000L }
            }
            val ends = workBuffer.mapNotNull { seg ->
                seg.completedAt?.takeIf { it > 1_000_000L }
                    ?: seg.tool?.finishedAt?.takeIf { it > 1_000_000L }
                    ?: seg.createdAt?.takeIf { it > 1_000_000L }
            }
            rawBlocks.add(
                AssistantRenderBlock.WorkGroup(
                    id = gid,
                    segments = workBuffer.toList(),
                    startedAt = starts.minOrNull(),
                    completedAt = ends.maxOrNull(),
                    isTailGroup = false
                )
            )
            workBuffer.clear()
        }

        for (seg in effectiveSegments) {
            when (seg.kind) {
                "thinking" -> {
                    if (!seg.text.isNullOrEmpty() || seg.isActive == true) {
                        workBuffer.add(seg)
                    }
                }
                "tool" -> {
                    if (seg.tool?.askQuestion != null) {
                        flushWorkBuffer()
                        rawBlocks.add(AssistantRenderBlock.Question(seg.tool.id, seg.tool))
                    } else if (seg.tool != null) {
                        workBuffer.add(seg)
                    }
                }
                "text" -> {
                    val txt = seg.text
                    if (!txt.isNullOrBlank()) {
                        flushWorkBuffer()
                        rawBlocks.add(AssistantRenderBlock.Text(id = seg.id, text = txt, createdAt = seg.createdAt))
                        hasAnyTextBlock = true
                    }
                }
                "plan" -> {
                    if (!emittedPlan && effectivePlanSteps.isNotEmpty()) {
                        flushWorkBuffer()
                        rawBlocks.add(AssistantRenderBlock.Plan(id = seg.id, items = effectivePlanSteps))
                        emittedPlan = true
                    }
                }
                "error" -> {
                    val errTxt = seg.text?.trim()
                    if (!errTxt.isNullOrEmpty()) {
                        flushWorkBuffer()
                        rawBlocks.add(AssistantRenderBlock.Error(id = seg.id, text = errTxt))
                    }
                }
            }
        }
        flushWorkBuffer()

        if (!emittedPlan && effectivePlanSteps.isNotEmpty()) {
            rawBlocks.add(0, AssistantRenderBlock.Plan(id = "plan-fallback-${message.id}", items = effectivePlanSteps))
        }
        if (!hasAnyTextBlock && message.content.isNotBlank()) {
            rawBlocks.add(
                AssistantRenderBlock.Text(
                    id = "content-fallback-${message.id}",
                    text = message.content,
                    createdAt = message.completedAt ?: message.createdAt
                )
            )
        }
        if (rawBlocks.isNotEmpty()) {
            val last = rawBlocks.last()
            if (last is AssistantRenderBlock.WorkGroup) {
                rawBlocks[rawBlocks.lastIndex] = last.copy(isTailGroup = true)
            }
        }
        rawBlocks.toList()
    }

    // 单蓝点仲裁：全回合同一时刻最多 1 个呼吸蓝点
    val pulseTarget = remember(renderBlocks, effectivePlanSteps, isLive, message.isWorkingPlaceholder) {
        if (!isLive) {
            ActivePulseTarget.None
        } else {
            var found: ActivePulseTarget = ActivePulseTarget.None
            // 1. 最晚运行中工具
            outerTool@ for (block in renderBlocks.asReversed()) {
                if (block is AssistantRenderBlock.WorkGroup) {
                    for (seg in block.segments.asReversed()) {
                        val t = seg.tool
                        if (seg.kind == "tool" && t != null && t.status == ToolExecutionStatus.RUNNING) {
                            found = ActivePulseTarget.Tool(block.id, t.id)
                            break@outerTool
                        }
                    }
                }
            }
            // 2. 最晚活跃思考
            if (found == ActivePulseTarget.None) {
                outerThink@ for (block in renderBlocks.asReversed()) {
                    if (block is AssistantRenderBlock.WorkGroup) {
                        for (seg in block.segments.asReversed()) {
                            if (seg.kind == "thinking" && seg.isActive == true) {
                                found = ActivePulseTarget.Thinking(block.id, seg.id)
                                break@outerThink
                            }
                        }
                    }
                }
            }
            // 3. 空白工作占位
            if (found == ActivePulseTarget.None && message.isWorkingPlaceholder && renderBlocks.isEmpty()) {
                found = ActivePulseTarget.Placeholder
            }
            // 4. 计划卡首个进行中步骤
            if (found == ActivePulseTarget.None) {
                val pIdx = effectivePlanSteps.indexOfFirst { it.status == "in_progress" }
                if (pIdx >= 0) found = ActivePulseTarget.PlanStep(pIdx)
            }
            found
        }
    }

    val totalWorkGroupCount = remember(renderBlocks) {
        renderBlocks.count { it is AssistantRenderBlock.WorkGroup }
    }
    val visibleArtifacts = remember(message.artifacts) {
        message.artifacts.filter { it.userFacing != false }
    }
    val copyText = remember(renderBlocks, message.content) {
        val joined = renderBlocks.mapNotNull { b ->
            if (b is AssistantRenderBlock.Text) b.text.trim().takeIf { it.isNotEmpty() } else null
        }.joinToString("\n\n")
        joined.ifBlank { message.content }
    }
    val trailingError = remember(renderBlocks, message.errorMessage) {
        val err = message.errorMessage?.trim().orEmpty()
        if (err.isEmpty()) null
        else if (renderBlocks.any { it is AssistantRenderBlock.Error && it.text == err }) null
        else err
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. 首包前 Working 呼吸点
        if (message.isWorkingPlaceholder && renderBlocks.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                if (pulseTarget == ActivePulseTarget.Placeholder) {
                    LivePulseDot(color = MaterialTheme.colorScheme.primary, size = 6.5.dp)
                } else {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), CircleShape)
                    )
                }
                Text(
                    text = message.focusText?.takeIf { it.isNotBlank() } ?: "正在处理中…",
                    fontSize = 13.5.sp,
                    color = tokens.secondaryText
                )
            }
        }

        // 2. 严格按时间线逐块线性渲染（正文直出、过程组默认展开、计划卡与内联错误原位展示）
        renderBlocks.forEach { block ->
            key(block.id) {
                when (block) {
                    is AssistantRenderBlock.Text -> {
                        MarkdownRenderView(
                            text = block.text,
                            showCodeLineNumbers = showCodeLineNumbers,
                            isStreaming = message.isStreaming,
                            onOpenFile = onOpenFile,
                            onOpenImage = { url -> onOpenMedia(url, null) },
                            loadMediaData = loadMediaData
                        )
                    }

                    is AssistantRenderBlock.Plan -> {
                        DesktopPlanStepsCard(
                            items = block.items,
                            isRunning = isLive,
                            activePulseStepIndex = (pulseTarget as? ActivePulseTarget.PlanStep)?.stepIndex ?: -1
                        )
                    }

                    is AssistantRenderBlock.WorkGroup -> {
                        val groupDurationMs = remember(block.startedAt, block.completedAt, totalWorkGroupCount, message.workedDurationMs) {
                            val s = block.startedAt
                            val e = block.completedAt
                            when {
                                s != null && e != null && e > s -> (e - s).toInt().coerceAtLeast(1000)
                                totalWorkGroupCount == 1 -> message.workedDurationMs
                                else -> null
                            }
                        }
                        val groupActive = isLive && block.isTailGroup
                        val activeToolId = (pulseTarget as? ActivePulseTarget.Tool)
                            ?.takeIf { it.workGroupId == block.id }?.toolId
                        val activeThinkingId = (pulseTarget as? ActivePulseTarget.Thinking)
                            ?.takeIf { it.workGroupId == block.id }?.segmentId
                        WorkedForCollapsibleView(
                            alwaysExpandThinking = alwaysExpandThinking,
                            groupId = "${message.id}-${block.id}",
                            segments = block.segments,
                            workedDurationMs = groupDurationMs,
                            focusText = if (groupActive) message.focusText else null,
                            isStreaming = groupActive,
                            activeToolPulseId = activeToolId,
                            activeThinkingPulseId = activeThinkingId,
                            thinkingStartedAt = message.thinkingStartedAt,
                            showCodeLineNumbers = showCodeLineNumbers,
                            loadMediaData = loadMediaData,
                            onOpenFile = onOpenFile,
                            onOpenStepDiff = onOpenStepDiff,
                            onOpenSubagent = onOpenSubagent,
                            onOpenMedia = onOpenMedia
                        )
                    }

                    is AssistantRenderBlock.Question -> QuestionCard(block.tool, onQuestion)
                    is AssistantRenderBlock.Error -> {
                        InlineErrorCard(text = block.text)
                    }
                }
            }
        }

        // 3. 审批卡片
        message.approvals.forEach { approval ->
            key(approval.id) {
                ApprovalActionCard(
                    approval = approval,
                    onDecide = { decision -> onDecideApproval(approval.id, decision) }
                )
            }
        }

        // 4. 永不折叠的轮次产物卡 & 文件改动汇总条
        if (visibleArtifacts.isNotEmpty() || (message.turnDiff != null && !message.isStreaming)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleArtifacts.forEach { artifact ->
                    key(artifact.id) {
                        DesktopArtifactCard(
                            artifact = artifact,
                            onClick = { onOpenArtifact(artifact) }
                        )
                    }
                }
                val diff = message.turnDiff
                if (diff != null && !message.isStreaming && diff.files.isNotEmpty()) {
                    ChangedFilesSummaryView(
                        summary = diff,
                        onReviewAll = { onOpenTurnDiff(diff, diff.files.firstOrNull()?.uri) },
                        onReviewFile = { uri -> onOpenTurnDiff(diff, uri) }
                    )
                }
            }
        }

        // 5. 未在内联段出现的尾部错误提示
        if (trailingError != null) {
            InlineErrorCard(text = trailingError)
        }

        // 6. 底部操作栏（复制 / 分享 / 绝对起止时间+耗时 / 模型标签）
        if (!message.isStreaming && copyText.isNotBlank()) {
            DesktopAssistantToolbar(
                copyText = copyText,
                startedAtMs = message.createdAt,
                completedAtMs = message.completedAt,
                workedDurationMs = message.workedDurationMs,
                modelLabel = message.modelLabel
            )
        }
    }
}

@Composable
private fun InlineErrorCard(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AntigravityColors.DangerRed.copy(alpha = 0.11f))
            .border(0.75.dp, AntigravityColors.DangerRed.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = AntigravityColors.DangerRed,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            fontSize = 13.sp,
            color = AntigravityColors.DangerRed
        )
    }
}

private sealed interface ProcessRenderItem {
    val key: String
    data class Thinking(val seg: ChatTimelineSegment) : ProcessRenderItem {
        override val key: String get() = "think-${seg.id}"
    }
    data class ToolGroup(val tools: List<ToolCallItem>) : ProcessRenderItem {
        override val key: String get() = "tools-${tools.firstOrNull()?.id.orEmpty()}"
    }
}

@Composable
private fun WorkedForCollapsibleView(
    alwaysExpandThinking: Boolean = false,
    groupId: String,
    segments: List<ChatTimelineSegment>,
    workedDurationMs: Int?,
    focusText: String?,
    isStreaming: Boolean,
    activeToolPulseId: String?,
    activeThinkingPulseId: String?,
    thinkingStartedAt: Long?,
    showCodeLineNumbers: Boolean,
    loadMediaData: suspend (String) -> ByteArray?,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenStepDiff: (ToolCallItem) -> Unit,
    onOpenSubagent: (String, String) -> Unit,
    onOpenMedia: (String, String?) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    // 默认展开（无论运行中还是已完成），点击标题随时可手动收起/展开
    var expanded by remember(groupId) { mutableStateOf(true) }

    val toolCount = remember(segments) { segments.count { it.kind == "tool" } }
    val hasThinking = remember(segments) { segments.any { it.kind == "thinking" } }

    val headerLabel = remember(isStreaming, focusText, workedDurationMs, toolCount, hasThinking) {
        when {
            isStreaming -> focusText?.takeIf { it.isNotBlank() } ?: "正在执行步骤"
            workedDurationMs != null && workedDurationMs > 0 -> "已运行 ${formatWorkedDuration(workedDurationMs)}"
            toolCount > 0 -> "已完成 $toolCount 项执行步骤"
            hasThinking -> "已完成思考"
            else -> "执行步骤"
        }
    }

    val groupedItems = remember(segments) {
        val out = mutableListOf<ProcessRenderItem>()
        val toolBatch = mutableListOf<ToolCallItem>()
        fun flushTools() {
            if (toolBatch.isNotEmpty()) {
                out.add(ProcessRenderItem.ToolGroup(toolBatch.toList()))
                toolBatch.clear()
            }
        }
        segments.forEach { seg ->
            when (seg.kind) {
                "tool" -> seg.tool?.let { toolBatch.add(it) }
                "thinking" -> {
                    flushTools()
                    out.add(ProcessRenderItem.Thinking(seg))
                }
            }
        }
        flushTools()
        out
    }

    val arrowRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = ExpressiveMotion.fastSpatial(),
        label = "worked_arrow"
    )
    val hasActivePulseInside = activeToolPulseId != null || activeThinkingPulseId != null

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!expanded && hasActivePulseInside) {
                LivePulseDot(color = MaterialTheme.colorScheme.primary, size = 5.5.dp)
            }
            Text(
                text = headerLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (isStreaming) tokens.primaryText else tokens.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(arrowRot)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groupedItems.forEach { item ->
                    key(item.key) {
                        when (item) {
                            is ProcessRenderItem.Thinking -> {
                                CollapsibleThinkingBlock(
                                    alwaysExpandThinking = alwaysExpandThinking,
                                    segment = item.seg,
                                    parentStreaming = isStreaming,
                                    allowPulse = activeThinkingPulseId == item.seg.id,
                                    startedAtMs = item.seg.createdAt ?: thinkingStartedAt,
                                    showCodeLineNumbers = showCodeLineNumbers,
                                    onOpenFile = onOpenFile,
                                    onOpenMedia = onOpenMedia,
                                    loadMediaData = loadMediaData
                                )
                            }

                            is ProcessRenderItem.ToolGroup -> {
                                CollapsibleToolGroupBlock(
                                    tools = item.tools,
                                    parentStreaming = isStreaming,
                                    activeToolPulseId = activeToolPulseId,
                                    onOpenFile = onOpenFile,
                                    onOpenStepDiff = onOpenStepDiff,
                                    onOpenSubagent = onOpenSubagent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleThinkingBlock(
    alwaysExpandThinking: Boolean = false,
    segment: ChatTimelineSegment,
    parentStreaming: Boolean,
    allowPulse: Boolean,
    startedAtMs: Long?,
    showCodeLineNumbers: Boolean,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenMedia: (String, String?) -> Unit,
    loadMediaData: suspend (String) -> ByteArray?
) {
    val tokens = LocalSurfaceTokens.current
    val isActive = segment.isActive == true && parentStreaming
    var expanded by remember(segment.id, alwaysExpandThinking) { mutableStateOf(alwaysExpandThinking) }
    var nowMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isActive, startedAtMs) {
        if (isActive) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val title = when {
        isActive -> {
            val sec = if (startedAtMs != null && startedAtMs > 0L) {
                ((nowMs - startedAtMs) / 1000L).coerceAtLeast(0L)
            } else 0L
            if (sec >= 60L) "正在思考 ${sec / 60}m ${sec % 60}s"
            else if (sec >= 1L) "正在思考 ${sec}s"
            else "正在思考…"
        }
        segment.durationSeconds != null && segment.durationSeconds > 0 -> {
            val s = segment.durationSeconds.roundToInt().coerceAtLeast(1)
            if (s >= 60) "已思考 ${s / 60} 分 ${s % 60} 秒" else "已思考 $s 秒"
        }
        else -> "思考过程"
    }

    val hasBody = !segment.text.isNullOrBlank()
    val railColor = tokens.cardBorder
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                .clickable(enabled = hasBody) { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isActive && allowPulse) {
                LivePulseDot(color = MaterialTheme.colorScheme.primary, size = 5.dp)
            } else {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    tint = if (isActive) MaterialTheme.colorScheme.primary else tokens.tertiaryText,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (isActive) tokens.primaryText else tokens.secondaryText
            )
            if (hasBody) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = tokens.tertiaryText,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // 用 drawBehind 绘制左侧竖条，彻底去除 IntrinsicSize.Min 与内部 MarkdownRenderView 的测量冲突
        AnimatedVisibility(visible = expanded && hasBody) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp)
                    .drawBehind {
                        val w = 1.5.dp.toPx()
                        drawRoundRect(
                            color = railColor,
                            topLeft = Offset.Zero,
                            size = Size(w, size.height),
                            cornerRadius = CornerRadius(w / 2f, w / 2f)
                        )
                    }
                    .padding(start = 11.5.dp)
            ) {
                MarkdownRenderView(
                    text = segment.text.orEmpty(),
                    showCodeLineNumbers = showCodeLineNumbers,
                    isStreaming = isActive,
                    compact = true,
                    tone = MarkdownTextTone.THINKING,
                    onOpenFile = onOpenFile,
                    onOpenImage = { url -> onOpenMedia(url, null) },
                    loadMediaData = loadMediaData
                )
            }
        }
    }
}

@Composable
private fun CollapsibleToolGroupBlock(
    tools: List<ToolCallItem>,
    parentStreaming: Boolean,
    activeToolPulseId: String?,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenStepDiff: (ToolCallItem) -> Unit,
    onOpenSubagent: (String, String) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    if (tools.size <= 1) {
        tools.firstOrNull()?.let { tool ->
            DesktopToolStepRow(
                tool = tool,
                parentStreaming = parentStreaming,
                allowPulse = activeToolPulseId == tool.id,
                onOpenFile = onOpenFile,
                onOpenStepDiff = onOpenStepDiff,
                onOpenSubagent = onOpenSubagent
            )
        }
        return
    }

    val hasPulsingChild = activeToolPulseId != null && tools.any { it.id == activeToolPulseId }
    var expanded by remember(tools.first().id) { mutableStateOf(true) }

    val summaryVerb = remember(tools) {
        val cats = tools.map { it.resolvedCategory }.distinct()
        cats.map {
            when (it) {
                "explore" -> "查阅了文件"
                "terminal" -> "运行了命令"
                "edit" -> "编辑了文件"
                "subagent" -> "调用了子代理"
                else -> "执行了工具"
            }
        }.joinToString("、")
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!expanded && hasPulsingChild) {
                LivePulseDot(color = MaterialTheme.colorScheme.primary, size = 5.dp)
            }
            Text(
                text = "$summaryVerb (${tools.size})",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = tokens.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier.size(15.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                tools.forEach { tool ->
                    key(tool.id) {
                        DesktopToolStepRow(
                            tool = tool,
                            parentStreaming = parentStreaming,
                            allowPulse = activeToolPulseId == tool.id,
                            onOpenFile = onOpenFile,
                            onOpenStepDiff = onOpenStepDiff,
                            onOpenSubagent = onOpenSubagent
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopToolStepRow(
    tool: ToolCallItem,
    parentStreaming: Boolean,
    allowPulse: Boolean,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenStepDiff: (ToolCallItem) -> Unit,
    onOpenSubagent: (String, String) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val clipboard = LocalClipboard.current.nativeClipboard
    val scope = rememberCoroutineScope()
    var detailExpanded by remember(tool.id) { mutableStateOf(false) }
    var copiedArgs by remember { mutableStateOf(false) }

    val effectivelyRunning = tool.status == ToolExecutionStatus.RUNNING && parentStreaming
    val effectiveStatus = if (tool.status == ToolExecutionStatus.RUNNING && !parentStreaming) {
        ToolExecutionStatus.COMPLETED
    } else tool.status

    val category = tool.resolvedCategory
    val hasDetails = tool.arguments.isNotBlank() || !tool.output.isNullOrBlank()
    val verbText = remember(tool.verb, tool.name, category, effectivelyRunning) {
        tool.verb?.takeIf { it.isNotBlank() } ?: when (category) {
            "terminal" -> if (effectivelyRunning) "正在运行命令" else "已运行"
            "edit" -> if (effectivelyRunning) "正在编辑" else "已编辑"
            "subagent" -> if (effectivelyRunning) "正在委派子代理" else "已调用子代理"
            "explore" -> if (effectivelyRunning) "正在查阅" else "已查阅"
            else -> if (effectivelyRunning) "正在执行" else "已完成"
        }
    }

    val fileTarget = remember(tool.fileUri, tool.startLine, tool.endLine) {
        val raw = tool.fileUri?.takeIf { it.isNotBlank() } ?: return@remember null
        val ref = FileReferenceCodec.parseFileURI(raw)
        FilePreviewTarget(
            uri = ref.cleanUri,
            displayName = ref.fileName,
            startLine = tool.startLine ?: ref.startLine,
            endLine = tool.endLine ?: ref.endLine
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .then(if (hasDetails) Modifier.heightIn(min = 48.dp).clickable { detailExpanded = !detailExpanded } else Modifier)
                .padding(vertical = 2.5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // 图标
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .align(Alignment.CenterVertically),
                contentAlignment = Alignment.Center
            ) {
                when {
                    effectivelyRunning && allowPulse -> LivePulseDot(color = MaterialTheme.colorScheme.primary, size = 5.dp)
                    effectivelyRunning -> Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    )
                    effectiveStatus == ToolExecutionStatus.FAILED -> Icon(
                        Icons.Rounded.Cancel, null, tint = AntigravityColors.DangerRed, modifier = Modifier.size(14.dp)
                    )
                    effectiveStatus == ToolExecutionStatus.REJECTED -> Icon(
                        Icons.Rounded.Block, null, tint = AntigravityColors.DangerRed, modifier = Modifier.size(14.dp)
                    )
                    effectiveStatus == ToolExecutionStatus.AWAITING_APPROVAL -> Icon(
                        Icons.Rounded.PanTool, null, tint = AntigravityColors.WarningAmber, modifier = Modifier.size(14.dp)
                    )
                    else -> {
                        val iconVec = when (category) {
                            "terminal" -> Icons.Rounded.Terminal
                            "edit" -> Icons.Rounded.Edit
                            "subagent" -> Icons.Rounded.AccountTree
                            "explore" -> Icons.Rounded.FindInPage
                            else -> Icons.Rounded.Build
                        }
                        Icon(iconVec, null, tint = tokens.tertiaryText, modifier = Modifier.size(14.dp))
                    }
                }
            }

            // 动词
            Text(
                text = verbText,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (effectivelyRunning) tokens.primaryText else tokens.secondaryText,
                modifier = Modifier.align(Alignment.CenterVertically)
            )

            // 文件胶囊 / 子代理胶囊 / 摘要
            when {
                fileTarget != null -> {
                    FileChipBadge(
                        fileName = fileTarget.displayName,
                        lineSuffix = fileTarget.lineSuffix,
                        compact = true,
                        onClick = { onOpenFile(fileTarget) }
                    )
                }

                !tool.subagentConversationId.isNullOrBlank() -> {
                    val subTitle = tool.summary.takeIf { it.isNotBlank() } ?: "查看子代理记录"
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f))
                            .heightIn(min = 48.dp).clickable { onOpenSubagent(tool.subagentConversationId, subTitle) }
                            .padding(horizontal = 7.dp, vertical = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AccountTree,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = subTitle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp)
                        )
                    }
                }

                tool.summary.isNotBlank() -> {
                    Text(
                        text = tool.summary,
                        fontSize = 12.sp,
                        fontFamily = if (category == "terminal") FontFamily.Monospace else FontFamily.Default,
                        color = tokens.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 200.dp)
                            .align(Alignment.CenterVertically)
                    )
                }
            }

            // Diff 增删胶囊（点击拉起单步 Diff）
            val adds = tool.diffAdditions ?: 0
            val dels = tool.diffDeletions ?: 0
            if (adds > 0 || dels > 0) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(tokens.subtleFill)
                        .then(
                            if (tool.stepIndex != null) Modifier.heightIn(min = 48.dp).clickable { onOpenStepDiff(tool) } else Modifier
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (adds > 0) {
                        Text(
                            text = "+$adds",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tokens.isDark) Color(0xFF66E87B) else Color(0xFF1E8638)
                        )
                    }
                    if (dels > 0) {
                        Text(
                            text = "-$dels",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tokens.isDark) Color(0xFFF59182) else Color(0xFFCF222E)
                        )
                    }
                }
            }

            // 结果条数胶囊
            tool.resultCount?.takeIf { it > 0 }?.let { cnt ->
                Text(
                    text = "$cnt 条",
                    fontSize = 11.sp,
                    color = tokens.secondaryText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(tokens.subtleFill)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            // 退出码胶囊
            tool.exitCode?.takeIf { it != 0 }?.let { code ->
                Text(
                    text = "exit $code",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = AntigravityColors.DangerRed,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AntigravityColors.DangerRed.copy(alpha = 0.13f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            // 耗时
            if (!effectivelyRunning) {
                tool.durationText?.let { dur ->
                    Text(
                        text = dur,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = tokens.tertiaryText,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }

            // 展开详情图标
            if (hasDetails) {
                Icon(
                    imageVector = if (detailExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = tokens.tertiaryText,
                    modifier = Modifier
                        .size(14.dp)
                        .align(Alignment.CenterVertically)
                )
            }
        }

        // 展开后的命令/参数与终端输出（双向可滚动！）
        AnimatedVisibility(visible = detailExpanded && hasDetails) {
            val boxShape = RoundedCornerShape(10.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp)
                    .clip(boxShape)
                    .background(tokens.cardSurface)
                    .border(0.7.dp, tokens.cardBorder, boxShape)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (tool.arguments.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = if (category == "terminal") "$ ${tool.arguments}" else tool.arguments,
                                fontSize = 12.sp,
                                lineHeight = 17.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = tokens.primaryText
                            )
                        }
                        Icon(
                            imageVector = if (copiedArgs) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "复制参数",
                            tint = if (copiedArgs) AntigravityColors.OnlineGreen else tokens.tertiaryText,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    clipboard.setPrimaryClip(ClipData.newPlainText(null, tool.arguments))
                                    copiedArgs = true
                                    scope.launch {
                                        delay(1500L)
                                        copiedArgs = false
                                    }
                                }.padding(14.dp)
                        )
                    }
                }

                if (!tool.output.isNullOrBlank()) {
                    if (tool.arguments.isNotBlank()) {
                        HorizontalDivider(color = tokens.cardBorder)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = tool.output,
                            fontSize = 11.5.sp,
                            lineHeight = 16.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = tokens.secondaryText
                        )
                    }
                }
            }
        }
    }
}

// MARK: - 产物卡片 & 文件改动汇总条 & 底部工具栏

@Composable
fun DesktopArtifactCard(
    artifact: ArtifactItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val shape = RoundedCornerShape(14.dp)
    val icon = when (artifact.kind.lowercase(Locale.US)) {
        "plan" -> Icons.AutoMirrored.Rounded.Assignment
        else -> Icons.Rounded.Description
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .border(0.75.dp, tokens.cardBorder, shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = artifact.title.ifBlank { "产物文档" },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (artifact.requestFeedback == true) {
                Text(
                    text = "待审阅",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 2.5.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = tokens.tertiaryText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        val summary = artifact.summary?.trim().orEmpty()
        if (summary.isNotEmpty()) {
            Text(
                text = summary,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = tokens.secondaryText,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ChangedFilesSummaryView(
    summary: TurnDiffSummary,
    onReviewAll: () -> Unit,
    onReviewFile: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    var expanded by remember(summary.turnStartIndex, summary.turnEndIndex, summary.files.size) { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val addColor = if (tokens.isDark) Color(0xFF66E87B) else Color(0xFF1E8638)
    val delColor = if (tokens.isDark) Color(0xFFF59182) else Color(0xFFCF222E)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .border(0.75.dp, tokens.cardBorder, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp).clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Difference,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "${summary.files.size} 个文件已修改",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText
            )
            if (summary.totalAdditions > 0) {
                Text(
                    text = "+${summary.totalAdditions}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = addColor
                )
            }
            if (summary.totalDeletions > 0) {
                Text(
                    text = "-${summary.totalDeletions}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = delColor
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier.size(16.dp)
            )

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = "审查",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f))
                    .heightIn(min = 48.dp).clickable(onClick = onReviewAll)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = tokens.cardBorder)
                summary.files.forEachIndexed { idx, file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp).clickable { onReviewFile(file.uri) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FileTypeMicroIcon(fileName = file.fileName, size = 15.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.fileName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (file.relativePath.isNotBlank() && file.relativePath != file.fileName) {
                                Text(
                                    text = file.relativePath,
                                    fontSize = 11.sp,
                                    color = tokens.tertiaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (file.additions > 0) {
                            Text(
                                text = "+${file.additions}",
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = addColor
                            )
                        }
                        if (file.deletions > 0) {
                            Text(
                                text = "-${file.deletions}",
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = delColor
                            )
                        }
                    }
                    if (idx < summary.files.lastIndex) {
                        HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopAssistantToolbar(
    copyText: String,
    startedAtMs: Long,
    completedAtMs: Long?,
    workedDurationMs: Int?,
    modelLabel: String?
) {
    val tokens = LocalSurfaceTokens.current
    val clipboard = LocalClipboard.current.nativeClipboard
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }

    val timeSpanLabel = remember(startedAtMs, completedAtMs, workedDurationMs) {
        formatAssistantTimeSpan(startedAtMs, completedAtMs, workedDurationMs)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            contentDescription = "复制回复",
            tint = if (copied) AntigravityColors.OnlineGreen else tokens.tertiaryText,
            modifier = Modifier
                .size(48.dp)
                .clickable {
                    clipboard.setPrimaryClip(ClipData.newPlainText(null, copyText))
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    copied = true
                    scope.launch {
                        delay(1500L)
                        copied = false
                    }
                }.padding(14.dp)
        )

        Icon(
            imageVector = Icons.Rounded.Share,
            contentDescription = "分享回复",
            tint = tokens.tertiaryText,
            modifier = Modifier
                .size(48.dp)
                .clickable {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, copyText)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "分享内容"))
                }.padding(14.dp)
        )

        if (timeSpanLabel.isNotEmpty()) {
            Text(
                text = timeSpanLabel,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = tokens.tertiaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        if (!modelLabel.isNullOrBlank()) {
            Text(
                text = modelLabel,
                fontSize = 11.5.sp,
                color = tokens.tertiaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatClockTime(epochMs: Long): String {
    val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    return zdt.format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA))
}

private fun formatAssistantTimeSpan(startedAtMs: Long, completedAtMs: Long?, workedDurationMs: Int?): String {
    val validStart = startedAtMs > 1_000_000L
    val validEnd = completedAtMs != null && completedAtMs > 1_000_000L
    val durMs = workedDurationMs?.takeIf { it >= 1000 }
        ?: if (validStart && validEnd && completedAtMs!! > startedAtMs) (completedAtMs - startedAtMs).toInt() else null
    val durSuffix = durMs?.takeIf { it >= 1000 }?.let { " · ${formatWorkedDuration(it)}" }.orEmpty()
    return when {
        validStart && validEnd -> {
            val sStr = formatClockTime(startedAtMs)
            val eStr = formatClockTime(completedAtMs!!)
            if (sStr != eStr) "$sStr → $eStr$durSuffix" else "$eStr$durSuffix"
        }
        validEnd -> "${formatClockTime(completedAtMs!!)}$durSuffix"
        validStart -> "${formatClockTime(startedAtMs)}$durSuffix"
        durMs != null -> formatWorkedDuration(durMs)
        else -> ""
    }
}

private fun formatWorkedDuration(ms: Int): String {
    val sec = (ms / 1000).coerceAtLeast(1)
    val hrs = sec / 3600
    val mins = (sec % 3600) / 60
    val remSec = sec % 60
    return when {
        hrs > 0 -> "${hrs}小时${if (mins > 0) "${mins}分" else ""}"
        mins > 0 -> "${mins}分${if (remSec > 0) "${remSec}秒" else ""}"
        else -> "${sec}秒"
    }
}

private fun formatRelativeTimeZh(epochMs: Long, nowMs: Long): String {
    val diffSec = ((nowMs - epochMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "刚刚"
        diffSec < 3600L -> "${diffSec / 60L}分钟前"
        diffSec < 86400L -> "${diffSec / 3600L}小时前"
        diffSec < 86400L * 7L -> "${diffSec / 86400L}天前"
        else -> {
            val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
            zdt.format(DateTimeFormatter.ofPattern("M/d HH:mm", Locale.CHINA))
        }
    }
}

private fun formatTimeSeparator(epochMs: Long): String {
    val zone = ZoneId.systemDefault()
    val zdt = Instant.ofEpochMilli(epochMs).atZone(zone)
    val today = LocalDate.now(zone)
    val date = zdt.toLocalDate()
    val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    return when {
        date == today -> zdt.format(timeFmt)
        date == today.minusDays(1) -> "昨天 ${zdt.format(timeFmt)}"
        else -> zdt.format(DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA))
    }
}
