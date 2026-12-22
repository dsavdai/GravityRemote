package com.antigravity.remote.ui.screens

import androidx.compose.foundation.layout.consumeWindowInsets
import android.content.ClipData
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import com.antigravity.remote.ui.components.ExpressiveMenu
import com.antigravity.remote.ui.components.ExpressiveMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.ui.components.PredictiveBackFullscreenDialog
import com.antigravity.remote.model.ArtifactItem
import com.antigravity.remote.model.ChatMessage
import com.antigravity.remote.model.DiffDocumentResponse
import com.antigravity.remote.model.DiffLineItem
import com.antigravity.remote.model.FilePreviewResponse
import com.antigravity.remote.model.ToolCallItem
import com.antigravity.remote.model.TurnDiffSummary
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.DesktopTurnView
import com.antigravity.remote.ui.components.ImageDecodeCache
import com.antigravity.remote.ui.markdown.FilePreviewTarget
import com.antigravity.remote.ui.markdown.FileTypeMicroIcon
import com.antigravity.remote.ui.markdown.MarkdownRenderView
import com.antigravity.remote.ui.markdown.SyntaxHighlighter
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import kotlinx.coroutines.CancellationException
import java.util.Locale

sealed interface DiffReviewRequest {
    data class Turn(
        val conversationId: String,
        val summary: TurnDiffSummary,
        val initialUri: String? = null
    ) : DiffReviewRequest

    data class Step(
        val conversationId: String,
        val stepIndex: Int,
        val fileUri: String?,
        val fileName: String?
    ) : DiffReviewRequest
}

data class MediaLightboxTarget(
    val uri: String,
    val title: String? = null
)

data class SubagentPreviewTarget(
    val conversationId: String,
    val title: String
)

// MARK: - 1. 代码与 Markdown 文件预览弹窗

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewSheet(
    target: FilePreviewTarget,
    appState: AppState,
    onOpenNestedFile: ((FilePreviewTarget) -> Unit)? = null,
    onOpenImage: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val clipboard = LocalClipboard.current.nativeClipboard
    var preview by remember(target.id) { mutableStateOf<FilePreviewResponse?>(null) }
    var errorMsg by remember(target.id) { mutableStateOf<String?>(null) }
    var loading by remember(target.id) { mutableStateOf(true) }
    var softWrap by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val isMarkdown = remember(preview?.language, target.displayName) {
        val lang = preview?.language?.lowercase(Locale.US).orEmpty()
        val name = target.displayName.lowercase(Locale.US)
        lang == "markdown" || name.endsWith(".md") || name.endsWith(".markdown")
    }
    var renderMarkdown by remember(target.id) {
        mutableStateOf(
            target.startLine == null && (
                target.displayName.lowercase(Locale.US).endsWith(".md") ||
                    target.displayName.lowercase(Locale.US).endsWith(".markdown")
                )
        )
    }

    LaunchedEffect(target.id) {
        loading = true
        errorMsg = null
        try {
            val res = appState.fetchFilePreview(target.uri, target.startLine, target.endLine)
            preview = res
            if (target.startLine == null && res.language.equals("markdown", ignoreCase = true)) {
                renderMarkdown = true
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            errorMsg = e.message ?: "无法加载文件内容"
        } finally {
            loading = false
        }
    }

    PredictiveBackFullscreenDialog(
        onDismissRequest = onDismiss
    ) {
        Scaffold(
            containerColor = if (tokens.isDark) Color(0xFF0F0F12) else Color(0xFFFAFBFD),
            topBar = {
                TopAppBar(
                    windowInsets = TopAppBarDefaults.windowInsets,
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FileTypeMicroIcon(fileName = target.displayName, size = 16.dp)
                            Text(
                                text = preview?.fileName?.ifBlank { target.displayName } ?: target.displayName,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭")
                        }
                    },
                    actions = {
                        if (isMarkdown && preview != null && !preview!!.isBinary) {
                            IconButton(onClick = { renderMarkdown = !renderMarkdown }) {
                                Icon(
                                    imageVector = if (renderMarkdown) Icons.Rounded.Code else Icons.Rounded.Visibility,
                                    contentDescription = if (renderMarkdown) "切换源码" else "Markdown 渲染",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (!renderMarkdown && preview != null && !preview!!.isBinary) {
                            IconButton(onClick = { softWrap = !softWrap }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.WrapText,
                                    contentDescription = "自动换行",
                                    tint = if (softWrap) MaterialTheme.colorScheme.primary else tokens.secondaryText
                                )
                            }
                        }
                        if (preview != null) {
                            Box {
                                IconButton(onClick = { showOverflowMenu = true }) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多操作")
                                }
                                ExpressiveMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false }
                                ) {
                                    if (!preview!!.isBinary && preview!!.content.isNotEmpty()) {
                                        ExpressiveMenuItem(
                                            text = { Text("复制文件内容") },
                                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                clipboard.setPrimaryClip(ClipData.newPlainText(null, preview!!.content))
                                                appState.showBanner("已复制文件内容")
                                            }
                                        )
                                    }
                                    if (preview!!.path.isNotBlank()) {
                                        ExpressiveMenuItem(
                                            text = { Text("复制本地路径") },
                                            leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                clipboard.setPrimaryClip(ClipData.newPlainText(null, preview!!.path))
                                                appState.showBanner("已复制文件路径")
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding).consumeWindowInsets(innerPadding)
            ) {
                when {
                    loading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AntigravityColors.BrandBlue)
                        }
                    }

                    errorMsg != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = AntigravityColors.DangerRed,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = errorMsg!!,
                                    fontSize = 14.sp,
                                    color = tokens.secondaryText,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    preview != null -> {
                        val doc = preview!!
                        // 元信息条
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tokens.subtleFill)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = doc.relativePath.ifBlank { doc.path },
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = tokens.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val rangeText = target.lineSuffix?.removePrefix("#")
                            if (!rangeText.isNullOrBlank()) {
                                Text(
                                    text = rangeText,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(AntigravityColors.BrandBlue.copy(alpha = 0.14f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            if (!doc.isBinary && doc.totalLines > 0) {
                                Text(
                                    text = "${doc.totalLines} 行",
                                    fontSize = 11.sp,
                                    color = tokens.tertiaryText
                                )
                            }
                        }
                        HorizontalDivider(color = tokens.cardBorder)

                        if (doc.isBinary) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.InsertDriveFile,
                                        contentDescription = null,
                                        tint = tokens.tertiaryText,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = "二进制文件，暂不支持文本预览",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = tokens.primaryText
                                    )
                                    Text(
                                        text = formatByteSize(doc.sizeBytes),
                                        fontSize = 12.5.sp,
                                        color = tokens.secondaryText
                                    )
                                }
                            }
                        } else if (renderMarkdown) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp)
                            ) {
                                MarkdownRenderView(
                                    text = doc.content,
                                    showCodeLineNumbers = appState.preferences.showCodeLineNumbers,
                                    onOpenFile = onOpenNestedFile,
                                    onOpenImage = onOpenImage,
                                    loadMediaData = { uri -> appState.fetchMediaData(uri) }
                                )
                            }
                        } else {
                            CodeLinesReader(
                                doc = doc,
                                highlightStart = target.startLine ?: doc.startLine,
                                highlightEnd = target.endLine ?: doc.endLine,
                                softWrap = softWrap
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeLinesReader(
    doc: FilePreviewResponse,
    highlightStart: Int?,
    highlightEnd: Int?,
    softWrap: Boolean
) {
    val tokens = LocalSurfaceTokens.current
    val lines = remember(doc.content) { doc.content.split("\n") }
    val highlightedLines = remember(lines, doc.language, tokens.isDark) {
        SyntaxHighlighter.highlightLines(lines, doc.language, tokens.isDark)
    }
    val listState = rememberLazyListState()
    val horizontalScroll = rememberScrollState()
    val gutterWidth = remember(lines.size) {
        when {
            lines.size >= 10000 -> 48.dp
            lines.size >= 1000 -> 42.dp
            lines.size >= 100 -> 34.dp
            else -> 28.dp
        }
    }

    LaunchedEffect(doc.id, highlightStart) {
        if (highlightStart != null && highlightStart > 1) {
            val targetIdx = (highlightStart - 4).coerceIn(0, maxOf(0, lines.lastIndex))
            listState.scrollToItem(targetIdx)
        }
    }

    val hlBg = if (tokens.isDark) Color(0xFF2F71E3).copy(alpha = 0.20f) else Color(0xFF2F75C3).copy(alpha = 0.13f)
    val gutterBg = if (tokens.isDark) Color(0xFF141418) else Color(0xFFF3F5FA)

    // 非折行模式下固定左侧行号列，仅右侧代码区横向滚动，浏览长代码行号始终可见
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 10.dp)
    ) {
        itemsIndexed(highlightedLines) { idx, annotatedLine ->
            val lineNo = idx + 1
            val inHighlight = highlightStart != null &&
                lineNo >= highlightStart &&
                lineNo <= (highlightEnd ?: highlightStart)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (inHighlight) hlBg else Color.Transparent)
                    .padding(vertical = 1.dp),
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier
                        .background(if (inHighlight) hlBg else gutterBg)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(19.dp)
                            .background(if (inHighlight) AntigravityColors.BrandBlue else Color.Transparent)
                    )
                    Text(
                        text = lineNo.toString(),
                        style = TextStyle(
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.End,
                            color = if (inHighlight) MaterialTheme.colorScheme.primary else tokens.tertiaryText
                        ),
                        modifier = Modifier
                            .width(gutterWidth)
                            .padding(end = 2.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(if (!softWrap) Modifier.horizontalScroll(horizontalScroll) else Modifier)
                        .padding(start = 8.dp, end = 16.dp)
                ) {
                    Text(
                        text = annotatedLine,
                        softWrap = softWrap,
                        style = TextStyle(
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    )
                }
            }
        }

        if (doc.truncated) {
            item {
                Text(
                    text = "文件较大，当前已展示前 260 KB 内容",
                    fontSize = 12.sp,
                    color = tokens.tertiaryText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                )
            }
        }
    }
}

// MARK: - 2. 轮次 / 单步 Unified Diff 审查弹窗

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffReviewSheet(
    request: DiffReviewRequest,
    appState: AppState,
    onOpenFullFile: (FilePreviewTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val initialUri = when (request) {
        is DiffReviewRequest.Turn -> request.initialUri ?: request.summary.files.firstOrNull()?.uri.orEmpty()
        is DiffReviewRequest.Step -> request.fileUri.orEmpty()
    }
    var selectedUri by remember(request) { mutableStateOf(initialUri) }
    var doc by remember(request) { mutableStateOf<DiffDocumentResponse?>(null) }
    var loading by remember(request) { mutableStateOf(true) }
    var errorMsg by remember(request) { mutableStateOf<String?>(null) }

    // 每次切换文件自动取消前序协程并校验 selectedUri 防慢请求覆盖
    LaunchedEffect(request, selectedUri) {
        val targetUri = selectedUri
        loading = true
        errorMsg = null
        try {
            val fetched = when (request) {
                is DiffReviewRequest.Turn -> appState.fetchTurnDiff(
                    conversationId = request.conversationId,
                    stepIndex = request.summary.turnEndIndex,
                    fileUri = targetUri
                )
                is DiffReviewRequest.Step -> appState.fetchStepDiff(
                    conversationId = request.conversationId,
                    stepIndex = request.stepIndex,
                    fileUri = targetUri.ifBlank { null }
                )
            }
            if (selectedUri == targetUri) {
                doc = fetched
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (selectedUri == targetUri) {
                errorMsg = e.message ?: "无法加载代码差异"
                doc = null
            }
        } finally {
            if (selectedUri == targetUri) {
                loading = false
            }
        }
    }

    val addColor = if (tokens.isDark) Color(0xFF66E87B) else Color(0xFF1E8638)
    val delColor = if (tokens.isDark) Color(0xFFF59182) else Color(0xFFCF222E)
    val addBg = if (tokens.isDark) Color(0xFF66E87B).copy(alpha = 0.14f) else Color(0xFF1E8638).copy(alpha = 0.13f)
    val delBg = if (tokens.isDark) Color(0xFFF59182).copy(alpha = 0.17f) else Color(0xFFFF0000).copy(alpha = 0.10f)
    val hunkBg = if (tokens.isDark) Color(0xFF2F71E3).copy(alpha = 0.16f) else Color(0xFF2F75C3).copy(alpha = 0.10f)
    val hunkFg = if (tokens.isDark) Color(0xFF6AA9F2) else Color(0xFF2F75C3)

    PredictiveBackFullscreenDialog(
        onDismissRequest = onDismiss
    ) {
        Scaffold(
            containerColor = if (tokens.isDark) Color(0xFF0F0F12) else Color(0xFFFAFBFD),
            topBar = {
                TopAppBar(
                    windowInsets = TopAppBarDefaults.windowInsets,
                    title = {
                        Text(
                            text = doc?.fileName?.ifBlank { "代码改动审查" } ?: "代码改动审查",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭")
                        }
                    },
                    actions = {
                        val openableUri = doc?.uri?.takeIf { it.isNotBlank() } ?: selectedUri.takeIf { it.isNotBlank() }
                        if (openableUri != null) {
                            TextButton(
                                onClick = {
                                    val firstStart = doc?.hunks?.firstOrNull()?.newStart
                                    val fname = doc?.fileName?.ifBlank { "文件" } ?: "文件"
                                    onOpenFullFile(
                                        FilePreviewTarget(
                                            uri = openableUri,
                                            displayName = fname,
                                            startLine = firstStart
                                        )
                                    )
                                }
                            ) {
                                Text("完整文件", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding).consumeWindowInsets(innerPadding)
            ) {
                // 多文件切换胶囊条
                if (request is DiffReviewRequest.Turn && request.summary.files.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        request.summary.files.forEach { file ->
                            val selected = file.uri == selectedUri
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) AntigravityColors.BrandBlue.copy(alpha = 0.16f)
                                        else tokens.subtleFill
                                    )
                                    .border(
                                        width = if (selected) 1.dp else 0.7.dp,
                                        color = if (selected) AntigravityColors.BrandBlue else tokens.cardBorder,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { selectedUri = file.uri }
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                FileTypeMicroIcon(fileName = file.fileName, size = 13.dp)
                                Text(
                                    text = file.fileName,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary else tokens.primaryText,
                                    maxLines = 1
                                )
                                if (file.additions > 0) {
                                    Text("+${file.additions}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = addColor)
                                }
                                if (file.deletions > 0) {
                                    Text("-${file.deletions}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = delColor)
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = tokens.cardBorder)
                }

                when {
                    loading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AntigravityColors.BrandBlue)
                        }
                    }

                    errorMsg != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(errorMsg!!, fontSize = 14.sp, color = tokens.secondaryText, textAlign = TextAlign.Center)
                        }
                    }

                    doc != null -> {
                        val d = doc!!
                        // Diff 元信息条
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tokens.subtleFill)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FileTypeMicroIcon(fileName = d.fileName, size = 14.dp)
                            Text(
                                text = d.relativePath.ifBlank { d.fileName },
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = tokens.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (d.additions > 0) {
                                Text("+${d.additions}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = addColor)
                            }
                            if (d.deletions > 0) {
                                Text("-${d.deletions}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = delColor)
                            }
                        }
                        HorizontalDivider(color = tokens.cardBorder)

                        if (d.hunks.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("该文件无文本差异", fontSize = 14.sp, color = tokens.secondaryText)
                            }
                        } else {
                            // 按 hunk 级统一高亮并扁平化为虚拟列表行，彻底避免千行 Diff 阻塞主线程
                            val diffRows = remember(d.id, d.language, tokens.isDark) {
                                buildList {
                                    d.hunks.forEachIndexed { hIdx, hunk ->
                                        if (hunk.header.isNotBlank()) {
                                            add(DiffRenderRow.HunkHeader(key = "h_$hIdx", header = hunk.header))
                                        }
                                        val highlightedHunkLines = SyntaxHighlighter.highlightLines(
                                            lines = hunk.lines.map { it.text },
                                            language = d.language,
                                            isDark = tokens.isDark
                                        )
                                        hunk.lines.forEachIndexed { lIdx, line ->
                                            add(
                                                DiffRenderRow.Line(
                                                    key = "l_${hIdx}_$lIdx",
                                                    item = line,
                                                    highlighted = highlightedHunkLines.getOrElse(lIdx) {
                                                        AnnotatedString(line.text)
                                                    }
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            val horizScroll = rememberScrollState()
                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val viewportMinWidth = maxWidth
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .horizontalScroll(horizScroll),
                                    contentPadding = PaddingValues(vertical = 8.dp)
                                ) {
                                    items(diffRows, key = { it.key }) { row ->
                                        when (row) {
                                            is DiffRenderRow.HunkHeader -> {
                                                Text(
                                                    text = row.header,
                                                    fontSize = 12.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = hunkFg,
                                                    softWrap = false,
                                                    modifier = Modifier
                                                        .widthIn(min = viewportMinWidth)
                                                        .background(hunkBg)
                                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                                )
                                            }

                                            is DiffRenderRow.Line -> {
                                                val line = row.item
                                                val rowBg = when (line.type) {
                                                    "add" -> addBg
                                                    "delete" -> delBg
                                                    else -> Color.Transparent
                                                }
                                                val marker = when (line.type) {
                                                    "add" -> "+"
                                                    "delete" -> "-"
                                                    else -> " "
                                                }
                                                val markerColor = when (line.type) {
                                                    "add" -> addColor
                                                    "delete" -> delColor
                                                    else -> tokens.tertiaryText
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .widthIn(min = viewportMinWidth)
                                                        .background(rowBg)
                                                        .padding(vertical = 1.dp),
                                                    verticalAlignment = Alignment.Top
                                                ) {
                                                    Text(
                                                        text = line.oldLine?.toString().orEmpty(),
                                                        fontSize = 11.5.sp,
                                                        lineHeight = 19.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        textAlign = TextAlign.End,
                                                        color = tokens.tertiaryText,
                                                        modifier = Modifier
                                                            .width(36.dp)
                                                            .padding(end = 6.dp)
                                                    )
                                                    Text(
                                                        text = line.newLine?.toString().orEmpty(),
                                                        fontSize = 11.5.sp,
                                                        lineHeight = 19.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        textAlign = TextAlign.End,
                                                        color = tokens.tertiaryText,
                                                        modifier = Modifier
                                                            .width(36.dp)
                                                            .padding(end = 6.dp)
                                                    )
                                                    Text(
                                                        text = marker,
                                                        fontSize = 12.5.sp,
                                                        lineHeight = 19.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.Bold,
                                                        color = markerColor,
                                                        modifier = Modifier.width(14.dp)
                                                    )
                                                    Text(
                                                        text = row.highlighted,
                                                        softWrap = false,
                                                        style = TextStyle(
                                                            fontSize = 13.sp,
                                                            lineHeight = 19.sp,
                                                            fontFamily = FontFamily.Monospace
                                                        ),
                                                        modifier = Modifier.padding(end = 20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (d.truncated) {
                                        item(key = "diff_truncated_footer") {
                                            Text(
                                                text = "差异内容较长，当前已展示前 1400 行",
                                                fontSize = 12.sp,
                                                color = tokens.tertiaryText,
                                                modifier = Modifier
                                                    .widthIn(min = viewportMinWidth)
                                                    .padding(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// MARK: - 3. 全屏缩放图片灯箱

@Composable
fun MediaLightboxSheet(
    target: MediaLightboxTarget,
    appState: AppState,
    onDismiss: () -> Unit
) {
    var bitmap by remember(target.uri) { mutableStateOf<ImageBitmap?>(ImageDecodeCache.getCached(target.uri, 2048)) }
    var failed by remember(target.uri) { mutableStateOf(false) }
    var scale by remember(target.uri) { mutableFloatStateOf(1f) }
    var offset by remember(target.uri) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(target.uri) {
        if (bitmap != null) {
            failed = false
            return@LaunchedEffect
        }
        failed = false
        val bytes = appState.fetchMediaData(target.uri)
        if (bytes != null && bytes.isNotEmpty()) {
            val decoded = ImageDecodeCache.decodeDownsampled(target.uri, bytes, maxDimensionPx = 2048)
            if (decoded != null) bitmap = decoded else failed = true
        } else {
            failed = true
        }
    }

    PredictiveBackFullscreenDialog(
        onDismissRequest = onDismiss,
        darkBackground = true
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale > 1.02f) {
                            Offset(offset.x + pan.x, offset.y + pan.y)
                        } else {
                            Offset.Zero
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.1f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.2f
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                bitmap != null -> {
                    Image(
                        bitmap = bitmap!!,
                        contentDescription = target.title ?: "图片预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                }

                failed -> {
                    Text("无法加载图片", fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f))
                }

                else -> {
                    CircularProgressIndicator(color = Color.White)
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!target.title.isNullOrBlank()) {
                    Text(
                        text = target.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
                }
            }
        }
    }
}

// MARK: - 4. 子代理只读会话快照弹窗（支持嵌套子代理递归栈钻取与逐层返回）

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubagentSessionSheet(
    target: SubagentPreviewTarget,
    appState: AppState,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onOpenArtifact: (ArtifactItem) -> Unit,
    onOpenDiff: (DiffReviewRequest) -> Unit,
    onOpenMedia: (MediaLightboxTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    var stack by remember(target) { mutableStateOf(listOf(target)) }
    val current = stack.last()
    var messages by remember(current.conversationId) { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var loading by remember(current.conversationId) { mutableStateOf(true) }
    var errorMsg by remember(current.conversationId) { mutableStateOf<String?>(null) }

    LaunchedEffect(current.conversationId) {
        loading = true
        errorMsg = null
        try {
            messages = appState.fetchConversationMessagesSnapshot(current.conversationId)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            errorMsg = e.message ?: "无法加载子代理会话记录"
        } finally {
            loading = false
        }
    }

    PredictiveBackFullscreenDialog(
        onDismissRequest = {
            if (stack.size > 1) {
                stack = stack.dropLast(1)
            } else {
                onDismiss()
            }
        }
    ) {
        Scaffold(
            containerColor = tokens.canvasBackground,
            topBar = {
                TopAppBar(
                    windowInsets = TopAppBarDefaults.windowInsets,
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.AccountTree,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = current.title.ifBlank { "子代理执行记录" },
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        if (stack.size > 1) {
                            IconButton(onClick = { stack = stack.dropLast(1) }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回上层子代理")
                            }
                        } else {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Rounded.Close, contentDescription = "关闭")
                            }
                        }
                    },
                    actions = {
                        if (stack.size > 1) {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Rounded.Close, contentDescription = "关闭全部")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        ) { innerPadding ->
            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding).consumeWindowInsets(innerPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = AntigravityColors.BrandBlue)
                    }
                }

                errorMsg != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding).consumeWindowInsets(innerPadding)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(errorMsg!!, fontSize = 14.sp, color = tokens.secondaryText)
                    }
                }

                messages.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding).consumeWindowInsets(innerPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("该子代理暂无可展示消息", fontSize = 14.sp, color = tokens.secondaryText)
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding).consumeWindowInsets(innerPadding),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(messages, key = { idx, m -> "${m.id}#$idx" }) { _, msg ->
                            DesktopTurnView(
                                alwaysExpandThinking = appState.preferences.alwaysExpandThinking,
                                message = msg,
                                conversationId = current.conversationId,
                                isConversationRunning = false,
                                showCodeLineNumbers = appState.preferences.showCodeLineNumbers,
                                loadMediaData = { uri -> appState.fetchMediaData(uri) },
                                onDecideApproval = { _, _ -> },
                                onOpenArtifact = onOpenArtifact,
                                onOpenFile = onOpenFile,
                                onOpenTurnDiff = { summary, uri ->
                                    onOpenDiff(DiffReviewRequest.Turn(current.conversationId, summary, uri))
                                },
                                onOpenStepDiff = { tool ->
                                    tool.stepIndex?.let { stepIdx ->
                                        onOpenDiff(DiffReviewRequest.Step(current.conversationId, stepIdx, tool.fileUri, tool.summary))
                                    }
                                },
                                onOpenMedia = { uri, title -> onOpenMedia(MediaLightboxTarget(uri, title)) },
                                onOpenSubagent = { subId, title ->
                                    if (subId.isNotBlank() && subId != current.conversationId) {
                                        stack = stack + SubagentPreviewTarget(subId, title)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface DiffRenderRow {
    val key: String

    data class HunkHeader(override val key: String, val header: String) : DiffRenderRow
    data class Line(
        override val key: String,
        val item: DiffLineItem,
        val highlighted: AnnotatedString
    ) : DiffRenderRow
}

private fun formatByteSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
