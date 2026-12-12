package com.antigravity.remote.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.security.MessageDigest
import java.util.Locale

/**
 * 原生多语言语法高亮器（对齐电脑版 Dark Okaidia / Light Prism + LRU 缓存 + 块注释 + Diff 模式）
 */
object SyntaxHighlighter {
    private const val MAX_CACHE_ENTRIES = 140
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, AnnotatedString>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    private data class Palette(
        val plain: Color,
        val keyword: Color,
        val string: Color,
        val comment: Color,
        val number: Color,
        val typeName: Color,
        val diffAdd: Color,
        val diffDel: Color,
        val diffHunk: Color
    )

    private fun paletteFor(isDark: Boolean): Palette = if (isDark) {
        Palette(
            plain = Color(0xFFF4F4F6),
            keyword = Color(0xFF66D9EF),
            string = Color(0xFFA6E22E),
            comment = Color(0xFF8292A2),
            number = Color(0xFFAE81FF),
            typeName = Color(0xFFE6DB74),
            diffAdd = Color(0xFF66E87B),
            diffDel = Color(0xFFF59182),
            diffHunk = Color(0xFF6AA9F2)
        )
    } else {
        Palette(
            plain = Color(0xFF1E2028),
            keyword = Color(0xFF0077AA),
            string = Color(0xFF5C8A00),
            comment = Color(0xFF708090),
            number = Color(0xFF990055),
            typeName = Color(0xFFDD4A68),
            diffAdd = Color(0xFF1E8638),
            diffDel = Color(0xFFCF222E),
            diffHunk = Color(0xFF2F75C3)
        )
    }

    private fun buildCacheKey(lang: String, isDark: Boolean, code: String): String {
        val mode = if (isDark) "d" else "l"
        if (code.length <= 160) {
            return "$lang|$mode|raw|$code"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(code.toByteArray(Charsets.UTF_8))
        val hex = CharArray(digest.size * 2)
        val digits = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return "$lang|$mode|${code.length}|${String(hex)}"
    }

    private data class HighlightState(
        val inBlockComment: Boolean = false,
        val tripleQuoteMarker: String? = null
    )

    private fun usesSlashComment(lang: String): Boolean = lang in setOf(
        "swift", "kotlin", "kt", "kts", "java", "ts", "typescript", "js", "javascript", "tsx", "jsx",
        "go", "golang", "rust", "rs", "c", "cpp", "cc", "h", "hpp", "objc", "m", "mm", "cs", "csharp",
        "dart", "scala", "groovy", "php", "jsonc", "scss", "less"
    )

    private fun supportsBlockComment(lang: String, isDiff: Boolean): Boolean = !isDiff && lang in setOf(
        "swift", "kotlin", "kt", "kts", "java", "ts", "typescript", "js", "javascript", "tsx", "jsx",
        "go", "golang", "rust", "rs", "c", "cpp", "cc", "h", "hpp", "objc", "m", "mm", "cs", "csharp",
        "dart", "scala", "groovy", "php", "css", "scss", "less", "sql", "jsonc"
    )

    private fun usesSingleQuoteString(lang: String): Boolean =
        lang !in setOf("rust", "rs", "text", "plaintext", "txt", "")

    fun highlight(
        code: String,
        language: String,
        isDark: Boolean,
        cacheResult: Boolean = true
    ): AnnotatedString {
        val lang = language.trim().lowercase(Locale.US)
        val cacheKey = buildCacheKey(lang, isDark, code)
        synchronized(cacheLock) {
            cache[cacheKey]?.let { return it }
        }

        val palette = paletteFor(isDark)
        val keywords = keywordSet(lang)
        val lines = code.split("\n")
        val isDiff = lang == "diff" || lang == "patch" || lang.startsWith("diff:")
        val allowBlockComment = supportsBlockComment(lang, isDiff)

        var state = HighlightState()
        val result = buildAnnotatedString {
            lines.forEachIndexed { lineIdx, line ->
                if (lineIdx > 0) append("\n")
                state = appendHighlightedLine(
                    line = line,
                    lang = lang,
                    keywords = keywords,
                    palette = palette,
                    isDiff = isDiff,
                    supportsBlockComment = allowBlockComment,
                    initialState = state
                )
            }
        }

        if (cacheResult) {
            synchronized(cacheLock) {
                cache[cacheKey] = result
            }
        }
        return result
    }

    /** 逐行高亮并保留跨行块注释与 Python 三引号状态（供 FilePreviewSheet 大文件 LazyColumn 高性能渲染） */
    fun highlightLines(lines: List<String>, language: String, isDark: Boolean): List<AnnotatedString> {
        val lang = language.trim().lowercase(Locale.US)
        val palette = paletteFor(isDark)
        val keywords = keywordSet(lang)
        val isDiff = lang == "diff" || lang == "patch" || lang.startsWith("diff:")
        val allowBlockComment = supportsBlockComment(lang, isDiff)
        var state = HighlightState()
        return lines.map { line ->
            buildAnnotatedString {
                state = appendHighlightedLine(
                    line = line,
                    lang = lang,
                    keywords = keywords,
                    palette = palette,
                    isDiff = isDiff,
                    supportsBlockComment = allowBlockComment,
                    initialState = state
                )
            }
        }
    }

    fun highlightLineSingle(line: String, language: String, isDark: Boolean): AnnotatedString {
        val lang = language.trim().lowercase(Locale.US)
        val palette = paletteFor(isDark)
        val keywords = keywordSet(lang)
        val isDiff = lang == "diff" || lang == "patch" || lang.startsWith("diff:")
        val allowBlockComment = supportsBlockComment(lang, isDiff)
        return buildAnnotatedString {
            appendHighlightedLine(
                line = line,
                lang = lang,
                keywords = keywords,
                palette = palette,
                isDiff = isDiff,
                supportsBlockComment = allowBlockComment,
                initialState = HighlightState()
            )
        }
    }

    private fun AnnotatedString.Builder.appendHighlightedLine(
        line: String,
        lang: String,
        keywords: Set<String>,
        palette: Palette,
        isDiff: Boolean,
        supportsBlockComment: Boolean,
        initialState: HighlightState
    ): HighlightState {
        fun emit(text: String, color: Color, bold: Boolean = false) {
            if (text.isEmpty()) return
            val start = length
            append(text)
            addStyle(
                SpanStyle(
                    color = color,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal
                ),
                start,
                length
            )
        }

        if (isDiff) {
            when {
                line.startsWith("@@") -> emit(line, palette.diffHunk, bold = true)
                line.startsWith("+") && !line.startsWith("+++") -> emit(line, palette.diffAdd)
                line.startsWith("-") && !line.startsWith("---") -> emit(line, palette.diffDel)
                line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") -> emit(line, palette.comment, bold = true)
                else -> emit(line, palette.plain)
            }
            return HighlightState()
        }

        val len = line.length
        var i = 0
        var inBlock = initialState.inBlockComment
        var tripleQuote = initialState.tripleQuoteMarker
        val isPython = lang == "python" || lang == "py"
        val allowSlash = usesSlashComment(lang)
        val allowSingleQuote = usesSingleQuoteString(lang)
        val usesHashComment = lang in setOf("python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "ruby", "toml", "ini", "properties")
        val usesDashComment = lang == "sql"

        while (i < len) {
            if (tripleQuote != null) {
                val closeIdx = line.indexOf(tripleQuote, i)
                if (closeIdx >= 0) {
                    emit(line.substring(i, closeIdx + 3), palette.string)
                    i = closeIdx + 3
                    tripleQuote = null
                    continue
                } else {
                    emit(line.substring(i), palette.string)
                    return HighlightState(inBlockComment = false, tripleQuoteMarker = tripleQuote)
                }
            }

            if (inBlock) {
                val closeIdx = line.indexOf("*/", i)
                if (closeIdx >= 0) {
                    emit(line.substring(i, closeIdx + 2), palette.comment)
                    i = closeIdx + 2
                    inBlock = false
                    continue
                } else {
                    emit(line.substring(i), palette.comment)
                    return HighlightState(inBlockComment = true, tripleQuoteMarker = null)
                }
            }

            val ch = line[i]

            if (supportsBlockComment && ch == '/' && i + 1 < len && line[i + 1] == '*') {
                val closeIdx = line.indexOf("*/", i + 2)
                if (closeIdx >= 0) {
                    emit(line.substring(i, closeIdx + 2), palette.comment)
                    i = closeIdx + 2
                    continue
                } else {
                    emit(line.substring(i), palette.comment)
                    return HighlightState(inBlockComment = true, tripleQuoteMarker = null)
                }
            }

            if (allowSlash && ch == '/' && i + 1 < len && line[i + 1] == '/') {
                emit(line.substring(i), palette.comment)
                break
            }
            if (usesHashComment && ch == '#') {
                emit(line.substring(i), palette.comment)
                break
            }
            if (usesDashComment && ch == '-' && i + 1 < len && line[i + 1] == '-') {
                emit(line.substring(i), palette.comment)
                break
            }

            if (isPython && (line.startsWith("\"\"\"", i) || line.startsWith("'''", i))) {
                val marker = line.substring(i, i + 3)
                val closeIdx = line.indexOf(marker, i + 3)
                if (closeIdx >= 0) {
                    emit(line.substring(i, closeIdx + 3), palette.string)
                    i = closeIdx + 3
                    continue
                } else {
                    emit(line.substring(i), palette.string)
                    return HighlightState(inBlockComment = false, tripleQuoteMarker = marker)
                }
            }

            if (ch == '"' || (ch == '\'' && allowSingleQuote) || ch == '`') {
                val quote = ch
                var j = i + 1
                while (j < len) {
                    if (line[j] == '\\' && j + 1 < len) {
                        j += 2
                        continue
                    }
                    if (line[j] == quote) {
                        j += 1
                        break
                    }
                    j += 1
                }
                emit(line.substring(i, j), palette.string)
                i = j
                continue
            }

            if (ch.isDigit()) {
                val isHex = ch == '0' && i + 1 < len && (line[i + 1] == 'x' || line[i + 1] == 'X')
                var j = if (isHex) i + 2 else i + 1
                while (j < len) {
                    val c = line[j]
                    val valid = if (isHex) {
                        c.isDigit() || c == '_' || c in 'a'..'f' || c in 'A'..'F'
                    } else {
                        c.isDigit() || c == '.' || c == '_'
                    }
                    if (!valid) break
                    j += 1
                }
                emit(line.substring(i, j), palette.number)
                i = j
                continue
            }

            if (ch.isLetter() || ch == '_' || ch == '@') {
                var j = i + 1
                while (j < len && (line[j].isLetterOrDigit() || line[j] == '_')) {
                    j += 1
                }
                val word = line.substring(i, j)
                when {
                    word.startsWith("@") -> emit(word, palette.keyword)
                    keywords.contains(word) -> emit(word, palette.keyword, bold = true)
                    word.length > 1 && word[0].isUpperCase() -> emit(word, palette.typeName)
                    else -> emit(word, palette.plain)
                }
                i = j
                continue
            }

            var j = i + 1
            while (j < len) {
                val next = line[j]
                if (next.isLetterOrDigit() || next == '_' || next == '@' ||
                    next == '"' || next == '\'' || next == '`' || next == '/' || next == '#' || next == '-'
                ) {
                    break
                }
                j += 1
            }
            emit(line.substring(i, j), palette.plain)
            i = j
        }
        return HighlightState(inBlockComment = inBlock, tripleQuoteMarker = tripleQuote)
    }

    private fun keywordSet(lang: String): Set<String> = when (lang) {
        "kotlin", "kt", "kts", "java" -> setOf(
            "package", "import", "class", "interface", "object", "enum", "data", "sealed", "fun",
            "val", "var", "if", "else", "when", "for", "in", "while", "do", "return", "throw",
            "try", "catch", "finally", "suspend", "private", "public", "internal", "protected",
            "override", "companion", "true", "false", "null", "this", "super", "is", "as"
        )
        "swift" -> setOf(
            "import", "struct", "class", "enum", "actor", "protocol", "extension", "func", "var",
            "let", "if", "else", "guard", "switch", "case", "default", "for", "in", "while",
            "repeat", "return", "throw", "throws", "try", "catch", "async", "await", "public",
            "private", "fileprivate", "internal", "open", "static", "final", "nonisolated",
            "some", "any", "true", "false", "nil", "self", "Self", "init", "deinit", "where"
        )
        "python", "py" -> setOf(
            "import", "from", "as", "def", "class", "async", "await", "if", "elif", "else", "for",
            "in", "while", "return", "yield", "try", "except", "finally", "raise", "with", "pass",
            "break", "continue", "lambda", "and", "or", "not", "is", "True", "False", "None", "self"
        )
        "ts", "typescript", "js", "javascript", "tsx", "jsx" -> setOf(
            "import", "export", "from", "const", "let", "var", "function", "class", "interface",
            "type", "enum", "async", "await", "return", "if", "else", "switch", "case", "for",
            "of", "in", "while", "try", "catch", "finally", "throw", "new", "true", "false",
            "null", "undefined", "this", "extends", "implements", "public", "private", "readonly"
        )
        "bash", "sh", "zsh", "shell" -> setOf(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "case", "esac",
            "function", "export", "local", "echo", "exit", "return", "set", "cd", "curl", "git",
            "gradle", "python3"
        )
        "json" -> setOf("true", "false", "null")
        "sql" -> setOf(
            "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
            "CREATE", "TABLE", "INDEX", "JOIN", "LEFT", "RIGHT", "INNER", "ON", "GROUP", "BY",
            "ORDER", "LIMIT", "AND", "OR", "NOT", "NULL", "AS", "select", "from", "where", "join",
            "order", "by", "limit"
        )
        "go", "golang" -> setOf(
            "package", "import", "func", "type", "struct", "interface", "var", "const", "if", "else",
            "switch", "case", "for", "range", "return", "go", "defer", "chan", "select", "map",
            "true", "false", "nil"
        )
        "rust", "rs" -> setOf(
            "fn", "let", "mut", "pub", "struct", "enum", "impl", "trait", "for", "in", "if", "else",
            "match", "while", "loop", "return", "async", "await", "use", "mod", "crate", "self",
            "Self", "true", "false", "Some", "None", "Ok", "Err"
        )
        else -> setOf(
            "if", "else", "for", "while", "return", "func", "function", "def", "class", "struct",
            "var", "let", "const", "import", "async", "await", "true", "false", "null", "nil"
        )
    }
}
