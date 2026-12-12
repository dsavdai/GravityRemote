package com.antigravity.remote.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import java.net.URLDecoder
import java.util.Locale

data class FilePreviewTarget(
    val uri: String,
    val displayName: String,
    val startLine: Int? = null,
    val endLine: Int? = null
) {
    val id: String get() = "$uri#${startLine ?: 0}-${endLine ?: 0}"

    val lineSuffix: String?
        get() {
            val s = startLine ?: return null
            val e = endLine
            return if (e != null && e > s) "#L$s-$e" else "#L$s"
        }
}

data class ParsedFileReference(
    val cleanUri: String,
    val fileName: String,
    val startLine: Int?,
    val endLine: Int?
)

object FileReferenceCodec {
    private val lineFragmentRegex = Regex("^[Ll](\\d+)(?:-[Ll]?(\\d+))?$")
    private val mediaExts = setOf("png", "jpg", "jpeg", "gif", "webp", "heic", "mp4", "mov", "mp3", "wav", "m4a", "pdf")

    fun parseFileURI(raw: String): ParsedFileReference {
        val trimmed = raw.trim()
        val lastHash = trimmed.lastIndexOf('#')
        var basePart = trimmed
        var startLine: Int? = null
        var endLine: Int? = null

        if (lastHash >= 0) {
            val candidateFrag = trimmed.substring(lastHash + 1).trim()
            val match = lineFragmentRegex.matchEntire(candidateFrag)
            if (match != null) {
                basePart = trimmed.substring(0, lastHash)
                startLine = match.groupValues[1].toIntOrNull()
                endLine = match.groupValues.getOrNull(2)?.toIntOrNull() ?: startLine
            }
        }

        val withoutScheme = if (basePart.startsWith("file://", ignoreCase = true)) {
            basePart.substring(7)
        } else {
            basePart
        }
        val decodedPath = decodePercentSafe(withoutScheme)
        val fileName = decodedPath.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { decodedPath }

        val cleanUri = if (basePart.startsWith("file://", ignoreCase = true)) {
            basePart
        } else if (basePart.startsWith("/")) {
            "file://$basePart"
        } else {
            basePart
        }

        return ParsedFileReference(
            cleanUri = cleanUri,
            fileName = fileName,
            startLine = startLine,
            endLine = endLine
        )
    }

    fun isMediaFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in mediaExts
    }

    fun cleanChipLabel(rawLabel: String, fallbackFileName: String): String {
        val stripped = rawLabel.trim().trim('`').trim()
        if (stripped.isEmpty()) return fallbackFileName
        val candidate = if (stripped.startsWith("file://", ignoreCase = true) || stripped.startsWith("/")) {
            parseFileURI(stripped).fileName
        } else {
            stripped
        }
        return candidate.ifBlank { fallbackFileName }
    }

    private fun decodePercentSafe(value: String): String {
        return try {
            val once = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
            if (once.contains("%")) {
                try {
                    URLDecoder.decode(once.replace("+", "%2B"), "UTF-8")
                } catch (_: Exception) {
                    once
                }
            } else {
                once
            }
        } catch (_: Exception) {
            value
        }
    }
}

sealed interface FileBadgeGlyph {
    data class TextGlyph(val text: String) : FileBadgeGlyph
    data class VectorGlyph(val icon: ImageVector) : FileBadgeGlyph
}

data class FileBadgeStyle(
    val glyph: FileBadgeGlyph,
    val lightTint: Color,
    val darkTint: Color
) {
    fun tint(isDark: Boolean): Color = if (isDark) darkTint else lightTint

    companion object {
        fun forFileName(fileName: String): FileBadgeStyle {
            val low = fileName.trim().lowercase(Locale.US)
            if (low == "dockerfile" || low.startsWith("dockerfile.")) {
                return FileBadgeStyle(FileBadgeGlyph.VectorGlyph(Icons.Rounded.Inventory2), Color(0xFF007ACC), Color(0xFF38BDF8))
            }
            if (low == "package.json" || low == "tsconfig.json") {
                return FileBadgeStyle(FileBadgeGlyph.TextGlyph("{}"), Color(0xFFC48A08), Color(0xFFF2C94C))
            }
            val ext = low.substringAfterLast('.', "")
            return when (ext) {
                "js", "mjs", "cjs", "jsx" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("JS"), Color(0xFFC98A00), Color(0xFFF2C94C))
                "ts", "tsx" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("TS"), Color(0xFF2F74C0), Color(0xFF569CD6))
                "md", "markdown", "mdx" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("M↓"), Color(0xFF2F74C0), Color(0xFF6AA9F2))
                "json", "jsonc", "jsonl" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("{}"), Color(0xFFC48A08), Color(0xFFF2C94C))
                "swift" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("SW"), Color(0xFFE8572A), Color(0xFFFF784E))
                "py", "pyi" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("PY"), Color(0xFF3572A5), Color(0xFF5BA4E6))
                "kt", "kts" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("KT"), Color(0xFF7F52FF), Color(0xFFA98BFF))
                "html", "htm", "xml", "plist", "svg" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("<>"), Color(0xFFD45526), Color(0xFFF07A4F))
                "css", "scss", "sass", "less" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("#"), Color(0xFF2674C9), Color(0xFF5BB3FF))
                "sh", "zsh", "bash", "fish" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph(">_"), Color(0xFF4A5568), Color(0xFFA0AEC0))
                "yml", "yaml", "toml", "ini", "env", "properties", "gradle" ->
                    FileBadgeStyle(FileBadgeGlyph.VectorGlyph(Icons.Rounded.Settings), Color(0xFF6B7280), Color(0xFF9CA3AF))
                "sql", "db", "sqlite" ->
                    FileBadgeStyle(FileBadgeGlyph.VectorGlyph(Icons.Rounded.Storage), Color(0xFF0D9488), Color(0xFF2DD4BF))
                "go" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("GO"), Color(0xFF00ADD8), Color(0xFF4DD9F5))
                "rs" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("RS"), Color(0xFFC45123), Color(0xFFEC7D52))
                "java" -> FileBadgeStyle(FileBadgeGlyph.TextGlyph("JV"), Color(0xFFB07219), Color(0xFFE29D3B))
                "c", "h", "cpp", "cc", "hpp", "m", "mm" ->
                    FileBadgeStyle(FileBadgeGlyph.TextGlyph("C"), Color(0xFF4E6BC4), Color(0xFF7E9BF2))
                "png", "jpg", "jpeg", "gif", "webp", "heic" ->
                    FileBadgeStyle(FileBadgeGlyph.VectorGlyph(Icons.Rounded.Image), Color(0xFF10B981), Color(0xFF34D399))
                "pdf" ->
                    FileBadgeStyle(FileBadgeGlyph.VectorGlyph(Icons.Rounded.PictureAsPdf), Color(0xFFDC2626), Color(0xFFF87171))
                "log", "txt", "csv" ->
                    FileBadgeStyle(FileBadgeGlyph.VectorGlyph(Icons.Rounded.Description), Color(0xFF71717A), Color(0xFFA1A1AA))
                else ->
                    FileBadgeStyle(FileBadgeGlyph.VectorGlyph(Icons.AutoMirrored.Rounded.InsertDriveFile), Color(0xFF6B7280), Color(0xFF9CA3AF))
            }
        }
    }
}

@Composable
fun FileTypeMicroIcon(
    fileName: String,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    val isDark = LocalSurfaceTokens.current.isDark
    val style = FileBadgeStyle.forFileName(fileName)
    val tint = style.tint(isDark)

    Box(
        modifier = modifier
            .height(size)
            .widthIn(min = size),
        contentAlignment = Alignment.Center
    ) {
        when (val g = style.glyph) {
            is FileBadgeGlyph.TextGlyph -> {
                val textSp = (size.value * 0.56f).coerceAtLeast(8.5f).sp
                Text(
                    text = g.text,
                    style = TextStyle(
                        fontSize = textSp,
                        lineHeight = textSp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = tint,
                        textAlign = TextAlign.Center,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
            is FileBadgeGlyph.VectorGlyph -> {
                Icon(
                    imageVector = g.icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(size * 0.92f)
                )
            }
        }
    }
}

@Composable
fun FileChipBadge(
    fileName: String,
    lineSuffix: String? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val tokens = LocalSurfaceTokens.current
    val shape = RoundedCornerShape(6.dp)
    val bg = if (tokens.isDark) Color.White.copy(alpha = 0.065f) else Color(0xFF0F172A).copy(alpha = 0.045f)
    val border = if (tokens.isDark) Color.White.copy(alpha = 0.11f) else Color(0xFF0F172A).copy(alpha = 0.10f)

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(0.7.dp, border, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(
                horizontal = if (compact) 6.dp else 7.dp,
                vertical = if (compact) 2.5.dp else 3.5.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.5.dp)
    ) {
        FileTypeMicroIcon(
            fileName = fileName,
            size = if (compact) 13.dp else 14.5.dp
        )
        Text(
            text = fileName,
            fontSize = if (compact) 12.sp else 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = tokens.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = if (compact) 170.dp else 210.dp)
        )
        if (!lineSuffix.isNullOrBlank()) {
            Text(
                text = lineSuffix,
                fontSize = if (compact) 11.sp else 11.5.sp,
                fontFamily = FontFamily.Monospace,
                color = tokens.secondaryText,
                maxLines = 1
            )
        }
    }
}
