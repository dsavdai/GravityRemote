package com.antigravity.remote.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import com.antigravity.remote.model.AntigravityModel
import com.antigravity.remote.model.ConversationTelemetry
import com.antigravity.remote.model.OrchestratorPlannerModel
import com.antigravity.remote.model.PendingComposerAttachment
import com.antigravity.remote.model.StudioOverview
import com.antigravity.remote.model.ThinkingEffortLevel
import com.antigravity.remote.ui.markdown.FileTypeMicroIcon
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.ExpressiveMotion
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.OfficialModelLogo
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Keep the editor's window and IME focused while this menu is open.
internal val attachmentMenuProperties = PopupProperties(
    focusable = false, dismissOnBackPress = true, dismissOnClickOutside = true
)

private const val MAX_ATTACHMENTS = 8
private const val MAX_ATTACHMENT_BYTES = 18 * 1024 * 1024
private const val MAX_RAW_IMAGE_BYTES = 40 * 1024 * 1024

/**
 * 饱满一体化 Material 3 柔雾风格输入岛（全量同步 iOS 附件选择/预览条 + 目标项目切换胶囊）
 */
@Composable
fun MorphingComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    selectedModel: AntigravityModel,
    onSelectModel: (AntigravityModel) -> Unit,
    selectedEffort: ThinkingEffortLevel,
    onSelectEffort: (ThinkingEffortLevel) -> Unit,
    selectedOrchestratorPlanner: OrchestratorPlannerModel,
    onSelectOrchestratorPlanner: (OrchestratorPlannerModel) -> Unit,
    placeholder: String,
    isStreaming: Boolean,
    allowQueueWhileStreaming: Boolean = false,
    showContextButton: Boolean = true,
    autoFocus: Boolean = false,
    availablePlanners: List<OrchestratorPlannerModel> = OrchestratorPlannerModel.entries,
    telemetry: ConversationTelemetry? = null,
    fallbackStudioOverview: StudioOverview? = null,
    attachments: List<PendingComposerAttachment> = emptyList(),
    onAttachmentsChange: ((List<PendingComposerAttachment>) -> Unit)? = null,
    selectedProjectName: String? = null,
    onTapProjectSelector: (() -> Unit)? = null,
    onInsertCompact: (() -> Unit)? = null,
    onOpenContextSheet: (() -> Unit)? = null,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    onComposerCardHeightChanged: ((Dp) -> Unit)? = null
) {
    val tokens = LocalSurfaceTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showSlashDeck by remember { mutableStateOf(false) }
    val slashBack = predictiveBackOverlay(showSlashDeck) { showSlashDeck = false }
    var showModelSheet by remember { mutableStateOf(false) }
    var showContextSheet by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    if (showAttachMenu) {
        PredictiveBackHandler(enabled = true) { events ->
            events.collect { }
            showAttachMenu = false
        }
    }
    val density = LocalDensity.current
    var isImportingAttachments by remember { mutableStateOf(false) }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            kotlinx.coroutines.delay(180L)
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    val canSend = text.trim().isNotEmpty() || attachments.isNotEmpty()
    val contextBadgeFraction = telemetry?.context?.usedFraction
    val isCompacting = telemetry?.context?.isCompacting == true
    val contextBadgeTint = when {
        isCompacting -> tokens.accentColor
        contextBadgeFraction != null && contextBadgeFraction >= 0.90 -> AntigravityColors.DangerRed
        contextBadgeFraction != null && contextBadgeFraction >= 0.75 -> AntigravityColors.WarningAmber
        contextBadgeFraction != null -> tokens.accentColor
        else -> AntigravityColors.OnlineGreen
    }
    val contextPillText = when {
        isCompacting -> "压缩中…"
        contextBadgeFraction != null -> "${(contextBadgeFraction.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%"
        else -> "上下文"
    }

    val primaryActionButtonSize = 40.dp
    val primaryActionIconSize = 20.dp
    val toolbarButtonHeight = 36.dp
    val toolbarButtonShape = CircleShape
    val toolbarIconSize = 15.dp
    val toolbarHorizontalPadding = 10.dp
    val toolbarItemSpacing = 4.dp

    fun handlePickedUris(uris: List<Uri>, preferImage: Boolean) {
        if (uris.isEmpty() || onAttachmentsChange == null) return
        val remaining = MAX_ATTACHMENTS - attachments.size
        if (remaining <= 0) {
            attachmentError = "单次最多附带 $MAX_ATTACHMENTS 个文件或图片"
            return
        }
        val toLoad = uris.take(remaining)
        if (uris.size > remaining) {
            attachmentError = "已自动截断，单次最多附带 $MAX_ATTACHMENTS 个文件或图片"
        } else {
            attachmentError = null
        }

        scope.launch {
            isImportingAttachments = true
            val imported = mutableListOf<PendingComposerAttachment>()
            var lastErr: String? = null
            withContext(Dispatchers.IO) {
                toLoad.forEachIndexed { idx, uri ->
                    when (val res = loadAttachmentFromUri(context, uri, preferImage, idx)) {
                        is LoadedAttachmentResult.Success -> imported.add(res.item)
                        is LoadedAttachmentResult.Error -> lastErr = res.message
                    }
                }
            }
            if (imported.isNotEmpty()) {
                onAttachmentsChange((attachments + imported).take(MAX_ATTACHMENTS))
            }
            if (lastErr != null) {
                attachmentError = lastErr
            }
            isImportingAttachments = false
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(6)
    ) { uris ->
        handlePickedUris(uris, preferImage = true)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        handlePickedUris(uris, preferImage = false)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(
            visible = showSlashDeck,
            modifier = slashBack.weight(1f, fill = false),
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom)
        ) {
            SlashCommandDeck(
                onSelect = { cmd ->
                    val next = if (text.isEmpty() || text == "/") cmd.command else cmd.command + text
                    onTextChange(next)
                    showSlashDeck = false
                    try {
                        focusRequester.requestFocus()
                    } catch (_: Exception) {
                    }
                }
            )
        }

        // 24dp 圆角饱满一体化输入盒
        val corner by animateDpAsState(
            if (text.contains('\n') || attachments.isNotEmpty()) 18.dp else 24.dp,
            ExpressiveMotion.spatial(), label = "composer corners"
        )
        // Even the padded rectangle clears the arc: hypot(24 - 12, 24 - 8) = 20 < 24.
        val composerShape = RoundedCornerShape(corner.coerceIn(18.dp, 24.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { size ->
                    onComposerCardHeightChanged?.invoke(with(density) { size.height.toDp() } + 12.dp)
                }
                .shadow(4.dp, composerShape, clip = false)
                .clip(composerShape)
                .background(tokens.composerSurface)
                .border(0.8.dp, tokens.composerBorder, composerShape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // 附件错误条
            if (!attachmentError.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AntigravityColors.WarningAmber.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = AntigravityColors.WarningAmber,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = attachmentError!!,
                        fontSize = 12.sp,
                        color = tokens.primaryText,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭提示",
                        tint = tokens.secondaryText,
                        modifier = Modifier
                            .size(48.dp)
                            .clickable { attachmentError = null }.padding(14.dp)
                    )
                }
            }

            // 待发附件横向预览条
            if (attachments.isNotEmpty() || isImportingAttachments) {
                PendingAttachmentsStrip(
                    attachments = attachments,
                    isImporting = isImportingAttachments,
                    onRemove = { id ->
                        onAttachmentsChange?.invoke(attachments.filterNot { it.id == id })
                    }
                )
            }

            // 上排输入主行
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(start = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.tertiaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = { next ->
                            onTextChange(next)
                            if (next == "/" && !showSlashDeck) {
                                showSlashDeck = true
                            }
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = tokens.primaryText),
                        maxLines = 6,
                        cursorBrush = SolidColor(tokens.accentColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp, max = if (attachments.isNotEmpty()) 104.dp else 136.dp)
                            .semantics { contentDescription = placeholder }
                            .padding(vertical = 12.dp)
                            .focusRequester(focusRequester)
                    )
                }

                // 运行中且允许插队时：输入内容或附带文件即呈现「独立停止钮 + 蓝色插队发送钮」（尺寸与圆角严格一致）
                if (isStreaming && allowQueueWhileStreaming && canSend) {
                    Row(
                        modifier = Modifier.padding(bottom = 1.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(primaryActionButtonSize)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .clickable { onStop() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "停止生成",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(primaryActionIconSize)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(primaryActionButtonSize)
                                .clip(CircleShape)
                                .background(tokens.primaryActionBg)
                                .clickable { onSend() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "插队发送",
                                tint = tokens.primaryActionContent,
                                modifier = Modifier.size(primaryActionIconSize)
                            )
                        }
                    }
                } else {
                    val sendEnabled = isStreaming || canSend
                    val actionBg = when {
                        isStreaming -> MaterialTheme.colorScheme.error
                        canSend -> tokens.primaryActionBg
                        else -> tokens.subtleFill
                    }
                    val actionTint = when {
                        isStreaming -> MaterialTheme.colorScheme.onError
                        canSend -> tokens.primaryActionContent
                        else -> tokens.tertiaryText
                    }
                    val actionColor by animateColorAsState(actionBg, ExpressiveMotion.effects(), label = "send fill")
                    Box(
                        modifier = Modifier
                            .padding(bottom = 1.dp)
                            .size(primaryActionButtonSize)
                            .clip(CircleShape)
                            .background(actionColor)
                            .clickable(enabled = sendEnabled) {
                                if (isStreaming) onStop() else onSend()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isStreaming) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                            contentDescription = if (isStreaming) "停止生成" else "发送",
                            tint = actionTint,
                            modifier = Modifier.size(primaryActionIconSize)
                        )
                    }
                }
            }

            // 下排工具栏（弹性自适应单行，杜绝横向滚动边界硬切右侧圆角）：每个按钮始终保持完整封闭的圆形/胶囊轮廓
            val hasProjectPill = !selectedProjectName.isNullOrBlank() && onTapProjectSelector != null
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // `+` 附件选择菜单（36dp 正圆）
                if (onAttachmentsChange != null) {
                    Box {
                        Box(
                            modifier = Modifier
                                .size(toolbarButtonHeight)
                                .clip(toolbarButtonShape)
                                .background(
                                    if (attachments.isNotEmpty()) tokens.accentSubtleBg
                                    else tokens.subtleFill
                                )
                                .clickable { showAttachMenu = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "添加附件",
                                tint = if (attachments.isNotEmpty()) tokens.accentColor else tokens.secondaryText,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        ExpressiveMenu(
                            expanded = showAttachMenu,
                            properties = attachmentMenuProperties,
                            onDismissRequest = { showAttachMenu = false }
                        ) {
                            ExpressiveMenuItem(
                                text = { Text("相册图片") },
                                leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                onClick = {
                                    showAttachMenu = false
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            )
                            ExpressiveMenuItem(
                                text = { Text("选取文件") },
                                leadingIcon = { Icon(Icons.Rounded.AttachFile, contentDescription = null) },
                                onClick = {
                                    showAttachMenu = false
                                    documentPickerLauncher.launch(arrayOf("*/*"))
                                }
                            )
                        }
                    }
                }

                // `/` 快捷指令按钮（与 `+` 对称的 36dp 正圆，紧凑美观且释放窄屏空间）
                Box(
                    modifier = Modifier
                        .size(toolbarButtonHeight)
                        .clip(toolbarButtonShape)
                        .background(
                            if (showSlashDeck) tokens.accentSubtleBg
                            else tokens.subtleFill
                        )
                        .semantics { contentDescription = if (showSlashDeck) "关闭指令菜单" else "打开指令菜单" }
                        .clickable { showSlashDeck = !showSlashDeck },
                    contentAlignment = Alignment.Center
                ) {
                    if (showSlashDeck) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = tokens.accentColor,
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        Text(
                            text = "/",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.secondaryText
                        )
                    }
                }

                // 可选：目标项目胶囊（仅在空间紧张时胶囊内部省略项目名，外轮廓始终完整圆角）
                if (hasProjectPill) {
                    Row(
                        modifier = Modifier
                            .weight(0.8f, fill = false)
                            .widthIn(max = 144.dp)
                            .heightIn(min = toolbarButtonHeight)
                            .clip(toolbarButtonShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .clickable(onClick = onTapProjectSelector!!)
                            .padding(horizontal = toolbarHorizontalPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(toolbarItemSpacing)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(toolbarIconSize)
                        )
                        Text(
                            text = selectedProjectName!!,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 模型 + 思考强度胶囊（保证右侧完整圆角，极窄屏仅在内部温和省略模型名）
                Row(
                    modifier = Modifier
                        .weight(1.2f, fill = false)
                        .widthIn(max = 212.dp)
                        .heightIn(min = toolbarButtonHeight)
                        .clip(toolbarButtonShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .clickable(onClickLabel = "选择模型与思考强度") { showModelSheet = true }
                        .padding(horizontal = toolbarHorizontalPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(toolbarItemSpacing)
                ) {
                    OfficialModelLogo(model = selectedModel, size = toolbarIconSize)

                    val modelLabel = when {
                        selectedModel == AntigravityModel.ORCHESTRATOR -> {
                            val effort = selectedOrchestratorPlanner.clampedEffort(selectedEffort)
                            "${selectedModel.shortTitle} · ${selectedOrchestratorPlanner.shortTitle} · ${effort.shortTitle}"
                        }
                        selectedModel.supportsAdjustableEffort ->
                            "${selectedModel.shortTitle} · ${selectedModel.clampedEffort(selectedEffort).shortTitle}"
                        else -> selectedModel.shortTitle
                    }
                    Text(
                        text = modelLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = tokens.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                // 上下文胶囊（仅在具体会话页展示，完整封闭圆角，不裁剪）
                if (showContextButton) {
                    Row(
                        modifier = Modifier
                            .widthIn(min = 64.dp)
                            .heightIn(min = toolbarButtonHeight)
                            .clip(toolbarButtonShape)
                            .background(tokens.subtleFill)
                            .clickable(onClickLabel = "查看上下文") {
                                onOpenContextSheet?.invoke()
                                showContextSheet = true
                            }
                            .padding(horizontal = toolbarHorizontalPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(toolbarItemSpacing, Alignment.CenterHorizontally)
                    ) {
                        if (contextBadgeFraction != null) {
                            val trackColor = tokens.primaryText.copy(alpha = 0.14f)
                            Canvas(modifier = Modifier.size(toolbarIconSize)) {
                                val stroke = 2.dp.toPx()
                                drawArc(
                                    color = trackColor,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = stroke)
                                )
                                drawArc(
                                    color = contextBadgeTint,
                                    startAngle = -90f,
                                    sweepAngle = (contextBadgeFraction.toFloat().coerceIn(0f, 1f) * 360f),
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = contextBadgeTint,
                                modifier = Modifier.size(toolbarIconSize)
                            )
                        }

                        Text(
                            text = contextPillText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (contextBadgeFraction != null) contextBadgeTint else tokens.secondaryText,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }

    if (showModelSheet) {
        ModelAndEffortSheet(
            selectedModel = selectedModel,
            selectedEffort = selectedEffort,
            selectedOrchestratorPlanner = selectedOrchestratorPlanner,
            availablePlanners = availablePlanners,
            onSelectModel = onSelectModel,
            onSelectEffort = onSelectEffort,
            onSelectOrchestratorPlanner = onSelectOrchestratorPlanner,
            onDismiss = { showModelSheet = false }
        )
    }

    if (showContextSheet) {
        ContextTelemetrySheet(
            telemetry = telemetry,
            studioOverview = fallbackStudioOverview,
            onCompact = onInsertCompact,
            onDismiss = { showContextSheet = false }
        )
    }
}

@Composable
private fun PendingAttachmentsStrip(
    attachments: List<PendingComposerAttachment>,
    isImporting: Boolean,
    onRemove: (String) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        attachments.forEach { att ->
            Box {
                val preview = Modifier.padding(top = 6.dp, end = 6.dp)
                if (att.isImage) {
                    val thumbKey = "att:${att.id}"
                    var bmp by remember(att.id) { mutableStateOf<ImageBitmap?>(ImageDecodeCache.getCached(thumbKey, 256)) }
                    LaunchedEffect(att.id) {
                        if (bmp == null) {
                            bmp = ImageDecodeCache.decodeDownsampled(thumbKey, att.data, maxDimensionPx = 256)
                        }
                    }
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = preview
                            .size(52.dp)
                            .clip(shape)
                            .background(tokens.subtleFill)
                            .border(0.75.dp, tokens.cardBorder, shape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp!!,
                                contentDescription = att.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Rounded.Image, contentDescription = null, tint = tokens.tertiaryText)
                        }
                    }
                } else {
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = preview
                            .height(52.dp)
                            .clip(shape)
                            .background(tokens.subtleFill)
                            .border(0.75.dp, tokens.cardBorder, shape)
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        FileTypeMicroIcon(fileName = att.fileName, size = 16.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = att.fileName,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 118.dp)
                            )
                            Text(
                                text = att.sizeText,
                                fontSize = 10.5.sp,
                                color = tokens.tertiaryText
                            )
                        }
                    }
                }

                // 右上角移除按钮
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable { onRemove(att.id) }
                        .padding(start = 12.dp, bottom = 12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.inverseSurface)
                        .border(1.dp, tokens.composerSurface, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "移除附件",
                        tint = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }

        if (isImporting) {
            Row(
                modifier = Modifier
                    .height(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.subtleFill)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text("读取中…", fontSize = 12.sp, color = tokens.secondaryText)
            }
        }
    }
}

private sealed interface LoadedAttachmentResult {
    data class Success(val item: PendingComposerAttachment) : LoadedAttachmentResult
    data class Error(val message: String) : LoadedAttachmentResult
}

private fun loadAttachmentFromUri(
    context: Context,
    uri: Uri,
    preferImage: Boolean,
    index: Int
): LoadedAttachmentResult {
    val resolver = context.contentResolver
    val detectedMime = resolver.getType(uri).orEmpty()
    var displayName = queryDisplayName(context, uri)
    val isImage = preferImage || detectedMime.lowercase(Locale.US).startsWith("image/")

    if (displayName.isBlank()) {
        val ext = if (isImage) "jpg" else "bin"
        displayName = "photo_${System.currentTimeMillis() / 1000}_${index + 1}.$ext"
    }

    return try {
        val reportedSize = queryFileSize(context, uri)
        val rawLimit = if (isImage) MAX_RAW_IMAGE_BYTES else MAX_ATTACHMENT_BYTES
        if (reportedSize > rawLimit) {
            val limitMb = rawLimit / (1024 * 1024)
            return LoadedAttachmentResult.Error("「$displayName」超过 ${limitMb}MB 安全上限")
        }

        val rawBytes = resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > rawLimit) {
                    val limitMb = rawLimit / (1024 * 1024)
                    return LoadedAttachmentResult.Error("「$displayName」超过 ${limitMb}MB 安全上限")
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return LoadedAttachmentResult.Error("无法读取「$displayName」")

        if (isImage) {
            val (compressed, finalMime, finalName) = compressImageIfNeeded(rawBytes, detectedMime, displayName)
            if (compressed.size > MAX_ATTACHMENT_BYTES) {
                return LoadedAttachmentResult.Error("「$finalName」超过 18MB 上限")
            }
            LoadedAttachmentResult.Success(
                PendingComposerAttachment(
                    fileName = finalName,
                    mimeType = finalMime,
                    data = compressed,
                    isImage = true
                )
            )
        } else {
            if (rawBytes.size > MAX_ATTACHMENT_BYTES) {
                return LoadedAttachmentResult.Error("「$displayName」超过 18MB 上限")
            }
            LoadedAttachmentResult.Success(
                PendingComposerAttachment(
                    fileName = displayName,
                    mimeType = detectedMime.ifBlank { "application/octet-stream" },
                    data = rawBytes,
                    isImage = false
                )
            )
        }
    } catch (_: OutOfMemoryError) {
        ImageDecodeCache.clear()
        LoadedAttachmentResult.Error("「$displayName」体积过大，内存不足无法加载")
    } catch (e: Exception) {
        LoadedAttachmentResult.Error("读取「$displayName」失败：${e.message ?: "权限或格式异常"}")
    }
}

private fun compressImageIfNeeded(
    rawBytes: ByteArray,
    originalMime: String,
    originalName: String
): Triple<ByteArray, String, String> {
    val scaled = ImageDecodeCache.decodeBytesToBitmap(rawBytes, maxDimensionPx = 2048)
        ?: return Triple(rawBytes, originalMime.ifBlank { "image/jpeg" }, originalName)

    val baos = ByteArrayOutputStream()
    try {
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
    } finally {
        scaled.recycle()
    }

    val jpegBytes = baos.toByteArray()
    val stem = originalName.substringBeforeLast('.', originalName)
    val jpgName = if (originalName.lowercase(Locale.US).endsWith(".jpg") || originalName.lowercase(Locale.US).endsWith(".jpeg")) {
        originalName
    } else {
        "$stem.jpg"
    }
    return Triple(jpegBytes, "image/jpeg", jpgName)
}

private fun queryFileSize(context: Context, uri: Uri): Long {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
            } else -1L
        } ?: -1L
    } catch (_: Exception) {
        -1L
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx).orEmpty() else ""
            } else ""
        }.orEmpty()
    } catch (_: Exception) {
        uri.lastPathSegment.orEmpty()
    }
}
