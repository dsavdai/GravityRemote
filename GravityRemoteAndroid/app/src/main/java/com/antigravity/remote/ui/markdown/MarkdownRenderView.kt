package com.antigravity.remote.ui.markdown

import androidx.compose.foundation.layout.consumeWindowInsets
import android.content.ClipData
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Pending
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.ui.components.PredictiveBackFullscreenDialog
import com.antigravity.remote.ui.components.ImageDecodeCache
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class MarkdownTextTone {
    PRIMARY,
    THINKING
}

private const val MAX_BLOCKQUOTE_DEPTH = 6

/**
 * 原生 Markdown 渲染视图（1:1 同步 iOS 最新 MarkdownRenderView）
 */
@Composable
fun MarkdownRenderView(
    text: String,
    showCodeLineNumbers: Boolean = true,
    isStreaming: Boolean = false,
    compact: Boolean = false,
    tone: MarkdownTextTone = MarkdownTextTone.PRIMARY,
    onOpenFile: ((FilePreviewTarget) -> Unit)? = null,
    onOpenImage: ((String) -> Unit)? = null,
    loadMediaData: (suspend (String) -> ByteArray?)? = null,
    enableSelection: Boolean = true,
    modifier: Modifier = Modifier,
    quoteDepth: Int = 0
) {
    val tokens = LocalSurfaceTokens.current
    val blocks = remember(text, isStreaming) { MarkdownBlockParser.parse(text, cacheResult = !isStreaming) }
    val blockSpacing = if (compact) 7.dp else 9.dp
    val bodyColor = when (tone) {
        MarkdownTextTone.PRIMARY -> tokens.primaryText
        MarkdownTextTone.THINKING -> if (tokens.isDark) Color(0xFFE4E4E7) else Color(0xFF27272A)
    }

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(blockSpacing)
        ) {
            blocks.forEach { block ->
                key(block.id, block::class) {
                    RenderMarkdownBlock(
                        block = block,
                        showCodeLineNumbers = showCodeLineNumbers,
                        isDark = tokens.isDark,
                        isStreaming = isStreaming,
                        compact = compact,
                        tone = tone,
                        bodyColor = bodyColor,
                        onOpenFile = onOpenFile,
                        onOpenImage = onOpenImage,
                        loadMediaData = loadMediaData,
                        quoteDepth = quoteDepth
                    )
                }
            }
        }
    }

    if (enableSelection) {
        SelectionContainer(modifier = modifier.fillMaxWidth()) {
            content()
        }
    } else {
        Box(modifier = modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun RenderMarkdownBlock(
    block: MarkdownBlock,
    showCodeLineNumbers: Boolean,
    isDark: Boolean,
    isStreaming: Boolean,
    compact: Boolean,
    tone: MarkdownTextTone,
    bodyColor: Color,
    onOpenFile: ((FilePreviewTarget) -> Unit)?,
    onOpenImage: ((String) -> Unit)?,
    loadMediaData: (suspend (String) -> ByteArray?)?,
    quoteDepth: Int = 0
) {
    val tokens = LocalSurfaceTokens.current
    val bodyFontSize = if (compact) 13.8.sp else 14.8.sp
    val bodyLineHeight = if (compact) 20.5.sp else 22.sp

    when (block) {
        is MarkdownBlock.Heading -> {
            val fontSize = headingFontSize(block.level, compact)
            val weight = if (block.level <= 2) FontWeight.Bold else FontWeight.SemiBold
            val topPad = when {
                compact -> 4.dp
                block.level <= 2 -> 14.dp
                block.level == 3 -> 8.dp
                else -> 5.dp
            }
            InlineMarkdownText(
                raw = block.text,
                isDark = isDark,
                baseColor = bodyColor,
                fontSize = fontSize,
                lineHeight = fontSize * 1.32f,
                fontWeight = weight,
                onOpenFile = onOpenFile,
                modifier = Modifier.padding(top = topPad)
            )
        }

        is MarkdownBlock.Paragraph -> {
            InlineMarkdownText(
                raw = block.text,
                isDark = isDark,
                baseColor = bodyColor,
                fontSize = bodyFontSize,
                lineHeight = bodyLineHeight,
                fontWeight = FontWeight.Normal,
                onOpenFile = onOpenFile
            )
        }

        is MarkdownBlock.CodeBlock -> {
            MarkdownCodeBlockView(
                language = block.language,
                code = block.code,
                isClosed = block.isClosed,
                showLineNumbers = showCodeLineNumbers,
                isStreaming = isStreaming
            )
        }

        is MarkdownBlock.MathBlock -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = block.expression,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Serif,
                    color = bodyColor
                )
            }
        }

        is MarkdownBlock.Image -> {
            MarkdownInlineImageBlock(
                alt = block.alt,
                url = block.url,
                loadMediaData = loadMediaData,
                onOpenImage = onOpenImage
            )
        }

        is MarkdownBlock.Blockquote -> {
            MarkdownBlockquoteView(
                alert = block.alert,
                lines = block.lines,
                showCodeLineNumbers = showCodeLineNumbers,
                isStreaming = isStreaming,
                compact = compact,
                tone = tone,
                bodyColor = bodyColor,
                onOpenFile = onOpenFile,
                onOpenImage = onOpenImage,
                loadMediaData = loadMediaData,
                quoteDepth = quoteDepth + 1
            )
        }

        is MarkdownBlock.BulletList -> {
            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.5.dp else 6.dp)) {
                block.items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (item.indentLevel * 16).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        when {
                            item.taskState != null -> {
                                val (iconVec, tint) = when (item.taskState) {
                                    MarkdownTaskState.CHECKED -> Icons.Rounded.CheckCircle to Color(0xFF63984F)
                                    MarkdownTaskState.IN_PROGRESS -> Icons.Rounded.Pending to AntigravityColors.BrandBlue
                                    MarkdownTaskState.UNCHECKED -> Icons.Rounded.RadioButtonUnchecked to tokens.secondaryText
                                }
                                Icon(
                                    imageVector = iconVec,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier
                                        .padding(top = 3.dp)
                                        .size(15.dp)
                                )
                            }
                            item.orderedIndex != null -> {
                                Text(
                                    text = "${item.orderedIndex}.",
                                    fontSize = bodyFontSize,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tokens.secondaryText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.widthIn(min = 20.dp)
                                )
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 8.5.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(tokens.secondaryText.copy(alpha = 0.75f))
                                )
                            }
                        }

                        val isChecked = item.taskState == MarkdownTaskState.CHECKED
                        InlineMarkdownText(
                            raw = item.text,
                            isDark = isDark,
                            baseColor = if (isChecked) tokens.secondaryText else bodyColor,
                            fontSize = bodyFontSize,
                            lineHeight = bodyLineHeight,
                            fontWeight = FontWeight.Normal,
                            strikeThrough = isChecked,
                            onOpenFile = onOpenFile,
                            modifier = Modifier
                                .weight(1f)
                                .alpha(if (isChecked) 0.65f else 1f)
                        )
                    }
                }
            }
        }

        is MarkdownBlock.Table -> {
            MarkdownTableView(
                headers = block.headers,
                alignments = block.alignments,
                rows = block.rows,
                isDark = isDark,
                onOpenFile = onOpenFile
            )
        }

        is MarkdownBlock.ThematicBreak -> {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = tokens.cardBorder
            )
        }
    }
}

private fun headingFontSize(level: Int, compact: Boolean): TextUnit {
    if (compact) {
        return maxOf(13f, 15.5f - (level - 1) * 0.7f).sp
    }
    return when (level) {
        1 -> 20.sp
        2 -> 17.5.sp
        3 -> 15.5.sp
        4 -> 14.5.sp
        else -> 14.sp
    }
}

/** 支持行内 FileChip（图标+圆角胶囊）与完整行内 Markdown 富文本 */
@Composable
private fun InlineMarkdownText(
    raw: String,
    isDark: Boolean,
    baseColor: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    fontWeight: FontWeight,
    strikeThrough: Boolean = false,
    textAlign: TextAlign = TextAlign.Unspecified,
    onOpenFile: ((FilePreviewTarget) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val currentOnOpenFile by rememberUpdatedState(onOpenFile)
    val hasFileHandler = onOpenFile != null
    val parsed = remember(raw, isDark, baseColor, fontSize, strikeThrough, hasFileHandler) {
        parseInlineMarkdownRich(
            raw = raw,
            isDark = isDark,
            baseColor = baseColor,
            codeFontSize = (fontSize.value * 0.89f).coerceIn(11.5f, 14f).sp,
            strikeThrough = strikeThrough,
            onOpenFile = if (hasFileHandler) { target -> currentOnOpenFile?.invoke(target) } else null
        )
    }

    val inlineContentMap = remember(parsed.inlineFileIcons, isDark) {
        parsed.inlineFileIcons.mapValues { (_, fileName) ->
            InlineTextContent(
                placeholder = Placeholder(
                    width = 16.5.sp,
                    height = 14.5.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                )
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    FileTypeMicroIcon(fileName = fileName, size = 13.5.dp)
                }
            }
        }
    }

    Text(
        text = parsed.annotatedString,
        inlineContent = inlineContentMap,
        style = TextStyle(
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            color = baseColor,
            textAlign = textAlign
        ),
        modifier = modifier
    )
}

@Composable
private fun MarkdownInlineImageBlock(
    alt: String,
    url: String,
    loadMediaData: (suspend (String) -> ByteArray?)?,
    onOpenImage: ((String) -> Unit)?
) {
    val tokens = LocalSurfaceTokens.current
    val latestLoadMediaData by rememberUpdatedState(loadMediaData)
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(ImageDecodeCache.getCached(url, 1080)) }
    var failed by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        val cached = ImageDecodeCache.getCached(url, 1080)
        if (cached != null) {
            bitmap = cached
            failed = false
            return@LaunchedEffect
        }
        bitmap = null
        failed = false
        val loader = latestLoadMediaData
        if (loader == null) {
            failed = true
            return@LaunchedEffect
        }
        val bytes = loader(url)
        if (bytes != null && bytes.isNotEmpty()) {
            val decoded = ImageDecodeCache.decodeDownsampled(url, bytes, maxDimensionPx = 1080)
            if (decoded != null) {
                bitmap = decoded
                failed = false
            } else {
                failed = true
            }
        } else {
            failed = true
        }
    }

    val shape = RoundedCornerShape(12.dp)
    if (bitmap != null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .border(0.75.dp, tokens.cardBorder, shape)
                .then(if (onOpenImage != null) Modifier.heightIn(min = 48.dp).clickable { onOpenImage(url) } else Modifier)
        ) {
            Image(
                bitmap = bitmap!!,
                contentDescription = alt.ifBlank { "图片" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
            )
        }
    } else if (failed) {
        val label = alt.ifBlank { FileReferenceCodec.parseFileURI(url).fileName }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(tokens.subtleFill)
                .border(0.7.dp, tokens.cardBorder, RoundedCornerShape(10.dp))
                .then(if (onOpenImage != null) Modifier.heightIn(min = 48.dp).clickable { onOpenImage(url) } else Modifier)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = null,
                tint = tokens.secondaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 12.5.sp,
                color = tokens.secondaryText
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(shape)
                .background(tokens.subtleFill),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = AntigravityColors.BrandBlue
            )
        }
    }
}

@Composable
private fun MarkdownCodeBlockView(
    language: String,
    code: String,
    isClosed: Boolean,
    showLineNumbers: Boolean,
    isStreaming: Boolean = false
) {
    val tokens = LocalSurfaceTokens.current
    val clipboard = LocalClipboard.current.nativeClipboard
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    var softWrap by remember { mutableStateOf(false) }
    var showFullScreen by remember { mutableStateOf(false) }

    val lines = remember(code) { code.split("\n") }
    val lineNumbersText = remember(lines.size) {
        (1..lines.size).joinToString("\n")
    }
    val highlighted = remember(code, language, tokens.isDark, isStreaming) {
        SyntaxHighlighter.highlight(code, language, tokens.isDark, cacheResult = !isStreaming)
    }

    val containerBg = tokens.cardSurface
    val headerBg = tokens.subtleFill
    val borderColor = tokens.cardBorder
    val shape = MaterialTheme.shapes.large

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerBg)
            .border(0.75.dp, borderColor, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBg)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = language.ifEmpty { "text" },
                style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f), maxLines = 1,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = tokens.secondaryText
            )

            if (!isClosed) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.8.dp,
                    color = AntigravityColors.BrandBlue
                )
            }

            // 自动换行切换
            Box(
                modifier = Modifier
                    .size(48.dp).clip(CircleShape)
                    .background(if (softWrap) AntigravityColors.BrandBlue.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { softWrap = !softWrap }
                    .padding(14.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.WrapText,
                    contentDescription = "自动换行",
                    tint = if (softWrap) AntigravityColors.BrandBlue else tokens.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }

            // 8 行及以上支持全屏查看
            if (lines.size >= 8) {
                Box(
                    modifier = Modifier
                        .size(48.dp).clip(CircleShape)
                        .clickable { showFullScreen = true }
                        .padding(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "全屏查看",
                        tint = tokens.secondaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp).clip(CircleShape)
                    .clickable {
                        clipboard.setPrimaryClip(ClipData.newPlainText(null, code))
                        copied = true
                        scope.launch {
                            delay(1600L)
                            copied = false
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = "复制代码",
                    tint = if (copied) AntigravityColors.OnlineGreen else tokens.secondaryText,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = if (copied) "已复制" else "复制",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (copied) AntigravityColors.OnlineGreen else tokens.secondaryText
                )
            }
        }

        HorizontalDivider(color = borderColor)

        val codeRowModifier = if (softWrap) {
            Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 10.dp)
        }

        Row(
            modifier = codeRowModifier,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            if (showLineNumbers && lines.size > 1 && !softWrap) {
                Text(
                    text = lineNumbersText,
                    style = TextStyle(
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.End,
                        color = tokens.tertiaryText
                    ),
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .widthIn(min = 20.dp)
                )
            }

            Text(
                text = highlighted,
                softWrap = softWrap,
                style = TextStyle(
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontFamily = FontFamily.Monospace
                ),
                modifier = Modifier
                    .padding(
                        start = if (showLineNumbers && lines.size > 1 && !softWrap) 0.dp else 12.dp,
                        end = 14.dp
                    )
            )
        }
    }

    if (showFullScreen) {
        CodeBlockFullScreenDialog(
            language = language,
            code = code,
            highlighted = highlighted,
            lineNumbersText = lineNumbersText,
            showLineNumbers = showLineNumbers && lines.size > 1,
            onDismiss = { showFullScreen = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodeBlockFullScreenDialog(
    language: String,
    code: String,
    highlighted: AnnotatedString,
    lineNumbersText: String,
    showLineNumbers: Boolean,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val clipboard = LocalClipboard.current.nativeClipboard
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }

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
                            text = language.ifBlank { "text" },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                clipboard.setPrimaryClip(ClipData.newPlainText(null, code))
                                copied = true
                                scope.launch {
                                    delay(1600L)
                                    copied = false
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "复制代码",
                                tint = if (copied) AntigravityColors.OnlineGreen else tokens.primaryText
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        ) { innerPadding ->
            SelectionContainer {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding).consumeWindowInsets(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 12.dp, horizontal = 12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (showLineNumbers) {
                            Text(
                                text = lineNumbersText,
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    fontFamily = FontFamily.Monospace,
                                    textAlign = TextAlign.End,
                                    color = tokens.tertiaryText
                                ),
                                modifier = Modifier.widthIn(min = 24.dp)
                            )
                        }
                        Text(
                            text = highlighted,
                            softWrap = false,
                            style = TextStyle(
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownBlockquoteView(
    alert: MarkdownAlertKind?,
    lines: List<String>,
    showCodeLineNumbers: Boolean,
    isStreaming: Boolean,
    compact: Boolean,
    tone: MarkdownTextTone,
    bodyColor: Color,
    onOpenFile: ((FilePreviewTarget) -> Unit)?,
    onOpenImage: ((String) -> Unit)?,
    loadMediaData: (suspend (String) -> ByteArray?)?,
    quoteDepth: Int = 1
) {
    val tokens = LocalSurfaceTokens.current
    val isDark = tokens.isDark
    val accent = when (alert) {
        MarkdownAlertKind.NOTE -> if (isDark) Color(0xFF58A6FF) else Color(0xFF0969DA)
        MarkdownAlertKind.TIP -> if (isDark) Color(0xFF3FB950) else Color(0xFF1A7F37)
        MarkdownAlertKind.IMPORTANT -> if (isDark) Color(0xFFA371F7) else Color(0xFF8250DF)
        MarkdownAlertKind.WARNING -> if (isDark) Color(0xFFD29922) else Color(0xFF9A6700)
        MarkdownAlertKind.CAUTION -> if (isDark) Color(0xFFF85149) else Color(0xFFCF222E)
        null -> tokens.secondaryText.copy(alpha = 0.55f)
    }
    val icon = when (alert) {
        MarkdownAlertKind.NOTE -> Icons.Rounded.Info
        MarkdownAlertKind.TIP -> Icons.Rounded.Lightbulb
        MarkdownAlertKind.IMPORTANT -> Icons.Rounded.PriorityHigh
        MarkdownAlertKind.WARNING -> Icons.Rounded.Warning
        MarkdownAlertKind.CAUTION -> Icons.Rounded.PanTool
        null -> null
    }
    val bgColor = if (alert != null) {
        accent.copy(alpha = if (isDark) 0.11f else 0.07f)
    } else {
        Color.Transparent
    }
    val bodyFontSize = if (compact) 13.8.sp else 14.8.sp
    val bodyLineHeight = if (compact) 20.5.sp else 22.sp
    val joinedText = remember(lines) { lines.joinToString("\n") }

    // 统一使用 Column + drawBehind 绘制左侧圆角竖条，彻底消除 IntrinsicSize.Min 与内部滚动/表格的测量冲突
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .padding(
                horizontal = if (alert != null) 12.dp else 4.dp,
                vertical = if (alert != null) 9.dp else 4.dp
            )
            .drawBehind {
                val barW = 3.5.dp.toPx()
                drawRoundRect(
                    color = accent,
                    topLeft = Offset.Zero,
                    size = Size(barW, size.height),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
            .padding(start = 13.5.dp, top = 1.dp, bottom = 1.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (alert != null && icon != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = alert.localizedTitle,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent
                )
            }
        }

        if (quoteDepth >= MAX_BLOCKQUOTE_DEPTH) {
            InlineMarkdownText(
                raw = joinedText,
                isDark = isDark,
                baseColor = bodyColor,
                fontSize = bodyFontSize,
                lineHeight = bodyLineHeight,
                fontWeight = FontWeight.Normal,
                onOpenFile = onOpenFile
            )
        } else {
            MarkdownRenderView(
                text = joinedText,
                showCodeLineNumbers = showCodeLineNumbers,
                isStreaming = isStreaming,
                compact = compact,
                tone = tone,
                onOpenFile = onOpenFile,
                onOpenImage = onOpenImage,
                loadMediaData = loadMediaData,
                enableSelection = false,
                quoteDepth = quoteDepth
            )
        }
    }
}

/**
 * 统一列宽两遍测量表格：
 * 先按列计算表头与所有数据行的最大自然宽（受限于 min/max 列宽），再用统一列宽精确重测每行高度与排布，
 * 彻底根治每行独立 Row 导致的各列错位问题。
 */
@Composable
private fun MarkdownTableView(
    headers: List<String>,
    alignments: List<MarkdownColumnAlignment>,
    rows: List<List<String>>,
    isDark: Boolean,
    onOpenFile: ((FilePreviewTarget) -> Unit)?
) {
    if (headers.isEmpty()) return
    val tokens = LocalSurfaceTokens.current
    val shape = RoundedCornerShape(12.dp)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)
    val headerBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val bodyBg = if (isDark) Color.White.copy(alpha = 0.03f) else Color.Black.copy(alpha = 0.015f)
    val altRowBg = if (isDark) Color.White.copy(alpha = 0.035f) else Color.Black.copy(alpha = 0.022f)
    val colCount = headers.size
    val totalRows = 1 + rows.size

    fun textAlignFor(col: Int): TextAlign = when (alignments.getOrNull(col) ?: MarkdownColumnAlignment.LEADING) {
        MarkdownColumnAlignment.LEADING -> TextAlign.Start
        MarkdownColumnAlignment.CENTER -> TextAlign.Center
        MarkdownColumnAlignment.TRAILING -> TextAlign.End
    }

    fun contentAlignmentFor(col: Int): Alignment = when (alignments.getOrNull(col) ?: MarkdownColumnAlignment.LEADING) {
        MarkdownColumnAlignment.LEADING -> Alignment.CenterStart
        MarkdownColumnAlignment.CENTER -> Alignment.Center
        MarkdownColumnAlignment.TRAILING -> Alignment.CenterEnd
    }

    val tableGeometry = remember(colCount, totalRows) {
        object {
            var rowHeights = IntArray(totalRows)
            var colWidths = IntArray(colCount)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bodyBg)
            .border(0.75.dp, borderColor, shape)
    ) {
        val availableWidthPx = constraints.maxWidth.coerceAtLeast(0)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Layout(
                modifier = Modifier.drawBehind {
                    val rHeights = tableGeometry.rowHeights
                    val cWidths = tableGeometry.colWidths
                    val strokePx = 0.75.dp.toPx()
                    val vDividerColor = borderColor.copy(alpha = if (isDark) 0.55f else 0.50f)
                    var y = 0f
                    for (r in rHeights.indices) {
                        val h = rHeights[r].toFloat()
                        if (r == 0) {
                            drawRect(
                                color = headerBg,
                                topLeft = Offset(0f, y),
                                size = androidx.compose.ui.geometry.Size(size.width, h)
                            )
                        } else {
                            if ((r - 1) % 2 == 1) {
                                drawRect(
                                    color = altRowBg,
                                    topLeft = Offset(0f, y),
                                    size = androidx.compose.ui.geometry.Size(size.width, h)
                                )
                            }
                            drawLine(
                                color = borderColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = strokePx
                            )
                        }
                        y += h
                    }
                    var x = 0f
                    for (c in 0 until (cWidths.size - 1)) {
                        x += cWidths[c].toFloat()
                        drawLine(
                            color = vDividerColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = strokePx * 0.8f
                        )
                    }
                },
                content = {
                    // Row 0: 表头单元格
                    headers.forEachIndexed { col, title ->
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = contentAlignmentFor(col)
                        ) {
                            InlineMarkdownText(
                                raw = title,
                                isDark = isDark,
                                baseColor = tokens.primaryText,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = textAlignFor(col),
                                onOpenFile = onOpenFile
                            )
                        }
                    }
                    // Row 1..N: 数据行单元格
                    rows.forEach { row ->
                        for (col in 0 until colCount) {
                            val value = row.getOrNull(col).orEmpty()
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                contentAlignment = contentAlignmentFor(col)
                            ) {
                                InlineMarkdownText(
                                    raw = value,
                                    isDark = isDark,
                                    baseColor = tokens.primaryText,
                                    fontSize = 13.sp,
                                    lineHeight = 18.5.sp,
                                    fontWeight = FontWeight.Normal,
                                    textAlign = textAlignFor(col),
                                    onOpenFile = onOpenFile
                                )
                            }
                        }
                    }
                }
            ) { measurables, constraints ->
                val minColPx = 76.dp.roundToPx()
                val maxColPx = 260.dp.roundToPx()
                val colWidths = IntArray(colCount) { minColPx }

                // 仅通过固有宽度估算自然列宽（绝不调用 measure()）
                for (r in 0 until totalRows) {
                    for (c in 0 until colCount) {
                        val idx = r * colCount + c
                        if (idx < measurables.size) {
                            val intrinsic = measurables[idx].maxIntrinsicWidth(Constraints.Infinity)
                            colWidths[c] = maxOf(colWidths[c], intrinsic.coerceIn(minColPx, maxColPx))
                        }
                    }
                }

                // 若总列宽小于卡片宽度，按比例把剩余宽度铺满，避免短表格右侧空缺
                val rawSum = colWidths.sum()
                if (availableWidthPx > rawSum && rawSum > 0) {
                    val extra = availableWidthPx - rawSum
                    var distributed = 0
                    for (c in 0 until colCount) {
                        val add = if (c == colCount - 1) {
                            extra - distributed
                        } else {
                            (extra.toLong() * colWidths[c] / rawSum).toInt()
                        }
                        colWidths[c] += add
                        distributed += add
                    }
                }

                // 严格唯一一次 measure()：每列统一精确宽度，记录行高并垂直居中摆放
                val rowHeights = IntArray(totalRows)
                val measured = arrayOfNulls<androidx.compose.ui.layout.Placeable>(measurables.size)
                for (r in 0 until totalRows) {
                    var maxH = 0
                    for (c in 0 until colCount) {
                        val idx = r * colCount + c
                        if (idx < measurables.size) {
                            val p = measurables[idx].measure(
                                Constraints(
                                    minWidth = colWidths[c],
                                    maxWidth = colWidths[c],
                                    minHeight = 0,
                                    maxHeight = Constraints.Infinity
                                )
                            )
                            measured[idx] = p
                            maxH = maxOf(maxH, p.height)
                        }
                    }
                    rowHeights[r] = maxH
                }

                tableGeometry.colWidths = colWidths
                tableGeometry.rowHeights = rowHeights

                val totalW = colWidths.sum().coerceAtLeast(constraints.minWidth)
                val totalH = rowHeights.sum().coerceAtLeast(constraints.minHeight)
                layout(totalW, totalH) {
                    var y = 0
                    for (r in 0 until totalRows) {
                        val rowH = rowHeights[r]
                        var x = 0
                        for (c in 0 until colCount) {
                            val idx = r * colCount + c
                            val p = measured[idx]
                            if (p != null) {
                                val dy = ((rowH - p.height) / 2).coerceAtLeast(0)
                                p.placeRelative(x, y + dy)
                            }
                            x += colWidths[c]
                        }
                        y += rowH
                    }
                }
            }
        }
    }
}

data class RichInlineMarkdownResult(
    val annotatedString: AnnotatedString,
    val inlineFileIcons: Map<String, String>
)

/**
 * 兼容旧签名的行内 Markdown 解析器（供单元测试及无文件回调场景复用）
 */
fun parseInlineMarkdown(
    raw: String,
    isDark: Boolean,
    baseColor: Color,
    strikeThrough: Boolean = false
): AnnotatedString = parseInlineMarkdownRich(
    raw = raw,
    isDark = isDark,
    baseColor = baseColor,
    strikeThrough = strikeThrough
).annotatedString

/**
 * 健壮单遍行内 Markdown 解析器：
 * - 支持反斜杠转义、多反引号定界（`` `a` ``）、`$...$` 行内数学公式保护；
 * - 粗体/斜体/粗斜体/删除线扫描闭合符时自动跳过反引号代码、链接与行内公式，彻底避免被代码里的 `*` 截断；
 * - 支持 `[label](file://...)` 带微标 FileChip（含粗体/斜体内嵌文件芯片不撕裂）与平衡括号 URL；
 * - 精准防护 `__init__`、`snake_case`、`2 * 3 * 4` 误触发；
 * - 跳过行内图片 `![alt](url)` 避免误渲染为破损链接。
 */
fun parseInlineMarkdownRich(
    raw: String,
    isDark: Boolean,
    baseColor: Color,
    codeFontSize: TextUnit = 13.sp,
    strikeThrough: Boolean = false,
    onOpenFile: ((FilePreviewTarget) -> Unit)? = null
): RichInlineMarkdownResult {
    val codeBg = if (isDark) Color.White.copy(alpha = 0.085f) else Color(0xFF0A0A0C).copy(alpha = 0.05f)
    val codeFg = if (isDark) Color(0xFFD7BA7D) else Color(0xFFA31515)
    val mathBg = if (isDark) Color.White.copy(alpha = 0.06f) else Color(0xFF0F172A).copy(alpha = 0.045f)
    val chipBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFF0F172A).copy(alpha = 0.06f)
    val linkColor = if (isDark) Color(0xFF6A9FCB) else Color(0xFF1D588E)
    val linkStyle = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline
        )
    )
    val fileLinkStyle = TextLinkStyles(
        style = SpanStyle(
            color = baseColor,
            background = chipBg,
            fontFamily = FontFamily.Monospace,
            fontSize = codeFontSize,
            fontWeight = FontWeight.Medium
        )
    )
    val inlineIcons = LinkedHashMap<String, String>()
    var iconCounter = 0

    fun findClosingDelimiterSkippingSpans(src: String, start: Int, delimiter: String): Int {
        val n = src.length
        val dLen = delimiter.length
        var j = start
        while (j <= n - dLen) {
            val ch = src[j]
            if (ch == '\\' && j + 1 < n) {
                j += 2
                continue
            }
            if (ch == '`') {
                var ticks = 0
                while (j + ticks < n && src[j + ticks] == '`') ticks += 1
                val close = findClosingBackticks(src, j + ticks, ticks)
                j = if (close >= 0) close + ticks else j + ticks
                continue
            }
            if (ch == '[' || (ch == '!' && j + 1 < n && src[j + 1] == '[')) {
                val bStart = if (ch == '!') j + 1 else j
                val bEnd = findMatchingBracket(src, bStart)
                if (bEnd > bStart && bEnd + 1 < n && src[bEnd + 1] == '(') {
                    val pEnd = findMatchingParen(src, bEnd + 1)
                    if (pEnd > bEnd + 1) {
                        j = pEnd + 1
                        continue
                    }
                }
            }
            if (ch == '$' && (j + 1 >= n || src[j + 1] != '$')) {
                val closeMath = findClosingInlineMath(src, j)
                if (closeMath > j) {
                    j = closeMath + 1
                    continue
                }
            }
            if (src.startsWith(delimiter, j)) {
                // 单字符定界符不误匹配双字符起始（如寻 `*` 时不抢先截断内部的 `**`）
                if (dLen == 1 && j + 1 < n && src[j + 1] == delimiter[0]) {
                    j += 2
                    continue
                }
                return j
            }
            j += 1
        }
        return -1
    }

    fun AnnotatedString.Builder.appendParsed(src: String, isStrike: Boolean, depth: Int = 0) {
        if (depth > 8) {
            append(src)
            return
        }
        if (isStrike) {
            pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
        }
        var i = 0
        val n = src.length
        while (i < n) {
            // 0. 反斜杠转义（\* \_ \` \\ \[ \] \~ \$）
            if (src[i] == '\\' && i + 1 < n && src[i + 1] in ESCAPABLE_MD_CHARS) {
                append(src[i + 1])
                i += 2
                continue
            }

            // 1. 多反引号安全行内代码 `...` / ``...``
            if (src[i] == '`') {
                var ticks = 0
                while (i + ticks < n && src[i + ticks] == '`') ticks += 1
                val close = findClosingBackticks(src, i + ticks, ticks)
                if (close >= 0) {
                    var code = src.substring(i + ticks, close)
                    if (code.length >= 2 && code.startsWith(" ") && code.endsWith(" ") && code.any { it != ' ' }) {
                        code = code.substring(1, code.length - 1)
                    }
                    val s = length
                    append(" $code ")
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = codeFontSize,
                            fontWeight = FontWeight.Medium,
                            background = codeBg,
                            color = codeFg
                        ),
                        s,
                        length
                    )
                    i = close + ticks
                    continue
                }
            }

            // 2. 行内数学公式 $...$（保护内部 * / _ 不被误解析）
            if (src[i] == '$' && (i == 0 || src[i - 1] != '$') && (i + 1 < n && src[i + 1] != '$')) {
                val closeMath = findClosingInlineMath(src, i)
                if (closeMath > i + 1) {
                    val expr = src.substring(i + 1, closeMath)
                    val s = length
                    append(" $expr ")
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic,
                            background = mathBg,
                            color = baseColor
                        ),
                        s,
                        length
                    )
                    i = closeMath + 1
                    continue
                }
            }

            // 3. 行内图片 ![alt](url)（防止被当作链接或乱码，渲染为清爽图片标签）
            if (src[i] == '!' && i + 1 < n && src[i + 1] == '[') {
                val closeBracket = findMatchingBracket(src, i + 1)
                if (closeBracket > i + 1 && closeBracket + 1 < n && src[closeBracket + 1] == '(') {
                    val closeParen = findMatchingParen(src, closeBracket + 1)
                    if (closeParen > closeBracket + 2) {
                        val alt = src.substring(i + 2, closeBracket).trim()
                        val url = src.substring(closeBracket + 2, closeParen).trim()
                        val display = alt.ifBlank { FileReferenceCodec.parseFileURI(url).fileName }
                        val s = length
                        append(" [图片: $display] ")
                        addStyle(
                            SpanStyle(
                                color = linkColor,
                                background = chipBg,
                                fontSize = codeFontSize,
                                fontWeight = FontWeight.Medium
                            ),
                            s,
                            length
                        )
                        i = closeParen + 1
                        continue
                    }
                }
            }

            // 4. Markdown 链接 [label](url)，支持 URL 内部平衡括号与含空格 file:// 路径
            if (src[i] == '[') {
                val closeBracket = findMatchingBracket(src, i)
                if (closeBracket > i && closeBracket + 1 < n && src[closeBracket + 1] == '(') {
                    val closeParen = findMatchingParen(src, closeBracket + 1)
                    if (closeParen > closeBracket + 2) {
                        val label = src.substring(i + 1, closeBracket)
                        val rawUrl = src.substring(closeBracket + 2, closeParen).trim()
                        val url = if (rawUrl.startsWith("<") && rawUrl.endsWith(">") && rawUrl.length > 2) {
                            rawUrl.substring(1, rawUrl.length - 1).trim()
                        } else rawUrl
                        if (url.startsWith("file://", ignoreCase = true)) {
                            val ref = FileReferenceCodec.parseFileURI(url)
                            val cleanLabel = FileReferenceCodec.cleanChipLabel(label, ref.fileName)
                            val target = FilePreviewTarget(
                                uri = ref.cleanUri,
                                displayName = cleanLabel,
                                startLine = ref.startLine,
                                endLine = ref.endLine
                            )
                            val suffix = if (!FileReferenceCodec.isMediaFile(ref.fileName)) {
                                target.lineSuffix.orEmpty()
                            } else ""
                            val chipText = "$cleanLabel$suffix"
                            val iconKey = "fc_${iconCounter++}"
                            inlineIcons[iconKey] = ref.fileName

                            if (onOpenFile != null) {
                                withLink(
                                    LinkAnnotation.Clickable(
                                        tag = "file:${target.id}",
                                        styles = fileLinkStyle,
                                        linkInteractionListener = { onOpenFile(target) }
                                    )
                                ) {
                                    append(" ")
                                    appendInlineContent(iconKey, "📄")
                                    append(" $chipText ")
                                }
                            } else {
                                val s = length
                                append(" ")
                                appendInlineContent(iconKey, "📄")
                                append(" $chipText ")
                                addStyle(
                                    SpanStyle(
                                        background = chipBg,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = codeFontSize,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    s,
                                    length
                                )
                            }
                        } else if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                            withLink(LinkAnnotation.Url(url = url, styles = linkStyle)) {
                                appendParsed(label, isStrike, depth + 1)
                            }
                        } else {
                            appendParsed(label, isStrike, depth + 1)
                        }
                        i = closeParen + 1
                        continue
                    }
                }
            }

            // 5. 粗斜体 ***...*** 或 ___...___
            if (src.startsWith("***", i) || src.startsWith("___", i)) {
                val marker = src.substring(i, i + 3)
                val prevAlnum = i > 0 && src[i - 1].isLetterOrDigit()
                val nextBlank = i + 3 >= n || src[i + 3].isWhitespace()
                if (!(marker == "___" && prevAlnum) && !nextBlank) {
                    val close = findClosingDelimiterSkippingSpans(src, i + 3, marker)
                    val afterCloseAlnum = close >= 0 && close + 3 < n && src[close + 3].isLetterOrDigit()
                    if (close > i + 3 && !(marker == "___" && afterCloseAlnum) && !src[close - 1].isWhitespace()) {
                        val inner = src.substring(i + 3, close)
                        val s = length
                        appendParsed(inner, isStrike, depth + 1)
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic), s, length)
                        i = close + 3
                        continue
                    }
                }
            }

            // 6. 粗体 **...** 或 __...__（防护标识符内部 __init__，且跳过反引号内星号）
            if (src.startsWith("**", i) || src.startsWith("__", i)) {
                val marker = src.substring(i, i + 2)
                val prevAlnum = i > 0 && src[i - 1].isLetterOrDigit()
                val nextBlank = i + 2 >= n || src[i + 2].isWhitespace()
                if (!(marker == "__" && prevAlnum) && !nextBlank) {
                    val close = findClosingDelimiterSkippingSpans(src, i + 2, marker)
                    val afterCloseAlnum = close >= 0 && close + 2 < n && src[close + 2].isLetterOrDigit()
                    if (close > i + 2 && !(marker == "__" && afterCloseAlnum) && !src[close - 1].isWhitespace()) {
                        val inner = src.substring(i + 2, close)
                        val s = length
                        appendParsed(inner, isStrike, depth + 1)
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold), s, length)
                        i = close + 2
                        continue
                    }
                }
            }

            // 7. 删除线 ~~...~~
            if (src.startsWith("~~", i)) {
                val close = findClosingDelimiterSkippingSpans(src, i + 2, "~~")
                if (close > i + 2) {
                    val inner = src.substring(i + 2, close)
                    val s = length
                    appendParsed(inner, isStrike = true, depth + 1)
                    addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s, length)
                    i = close + 2
                    continue
                }
            }

            // 8. 斜体 *...* 或 _..._（防护 2 * 3 * 4 与 snake_case）
            if ((src[i] == '*' || src[i] == '_') && i + 1 < n && src[i + 1] != src[i] && !src[i + 1].isWhitespace()) {
                val delimChar = src[i]
                val prevWord = i > 0 && (src[i - 1].isLetterOrDigit() || src[i - 1] == '_')
                if (!(delimChar == '_' && prevWord)) {
                    val close = findClosingDelimiterSkippingSpans(src, i + 1, delimChar.toString())
                    val afterWord = close >= 0 && close + 1 < n && (src[close + 1].isLetterOrDigit() || src[close + 1] == '_')
                    if (close > i + 1 && !src[close - 1].isWhitespace() && !(delimChar == '_' && afterWord)) {
                        val inner = src.substring(i + 1, close)
                        val s = length
                        appendParsed(inner, isStrike, depth + 1)
                        addStyle(SpanStyle(fontStyle = FontStyle.Italic), s, length)
                        i = close + 1
                        continue
                    }
                }
            }

            // 9. 裸 https:// 或 http:// 链接（支持平衡括号）
            if (src.startsWith("https://", i) || src.startsWith("http://", i)) {
                var end = i
                var parenDepth = 0
                while (end < n) {
                    val c = src[end]
                    if (c.isWhitespace() || c in charArrayOf(']', ',', '。', '，', ';', '；', '>', '<')) break
                    if (c == '(') parenDepth += 1
                    else if (c == ')') {
                        if (parenDepth == 0) break
                        parenDepth -= 1
                    }
                    end += 1
                }
                val url = src.substring(i, end).trimEnd('.', '!', '?')
                if (url.length > 8) {
                    withLink(LinkAnnotation.Url(url = url, styles = linkStyle)) {
                        append(url)
                    }
                    i += url.length
                    continue
                }
            }

            append(src[i])
            i += 1
        }
        if (isStrike) {
            pop()
        }
    }

    val annotated = buildAnnotatedString {
        appendParsed(raw, strikeThrough)
    }
    return RichInlineMarkdownResult(annotated, inlineIcons)
}

private val ESCAPABLE_MD_CHARS = setOf('\\', '*', '_', '`', '[', ']', '(', ')', '~', '$', '#', '+', '-', '!', '>', '|')

private fun findClosingBackticks(src: String, start: Int, count: Int): Int {
    val n = src.length
    var j = start
    while (j < n) {
        if (src[j] == '`') {
            var run = 0
            while (j + run < n && src[j + run] == '`') run += 1
            if (run == count) return j
            j += run
        } else {
            j += 1
        }
    }
    return -1
}

private fun findClosingInlineMath(src: String, openIdx: Int): Int {
    val n = src.length
    if (openIdx + 1 >= n || src[openIdx + 1].isWhitespace()) return -1
    var j = openIdx + 1
    while (j < n) {
        val ch = src[j]
        if (ch == '\\' && j + 1 < n) {
            j += 2
            continue
        }
        if (ch == '\n') return -1
        if (ch == '$' && !src[j - 1].isWhitespace() && (j + 1 >= n || !src[j + 1].isDigit())) {
            return j
        }
        j += 1
    }
    return -1
}

private fun findMatchingBracket(src: String, openIdx: Int): Int {
    var depth = 0
    var i = openIdx
    while (i < src.length) {
        when (src[i]) {
            '\\' -> i += 2
            '[' -> {
                depth += 1
                i += 1
            }
            ']' -> {
                depth -= 1
                if (depth == 0) return i
                i += 1
            }
            else -> i += 1
        }
    }
    return -1
}

private fun findMatchingParen(src: String, openIdx: Int): Int {
    var depth = 0
    var i = openIdx
    while (i < src.length) {
        when (src[i]) {
            '\\' -> i += 2
            '(' -> {
                depth += 1
                i += 1
            }
            ')' -> {
                depth -= 1
                if (depth == 0) return i
                i += 1
            }
            else -> i += 1
        }
    }
    return -1
}
