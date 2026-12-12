package com.antigravity.remote.ui.markdown

enum class MarkdownAlertKind(val rawValue: String, val localizedTitle: String) {
    NOTE("NOTE", "说明"),
    TIP("TIP", "提示"),
    IMPORTANT("IMPORTANT", "重要"),
    WARNING("WARNING", "注意"),
    CAUTION("CAUTION", "警示")
}

enum class MarkdownColumnAlignment {
    LEADING,
    CENTER,
    TRAILING
}

enum class MarkdownTaskState {
    UNCHECKED,
    IN_PROGRESS,
    CHECKED
}

data class MarkdownListItem(
    val id: Int,
    val indentLevel: Int,
    val orderedIndex: Int? = null,
    val taskState: MarkdownTaskState? = null,
    val text: String
) {
    /** 兼容既有判断逻辑 */
    val taskChecked: Boolean?
        get() = when (taskState) {
            MarkdownTaskState.CHECKED -> true
            MarkdownTaskState.UNCHECKED, MarkdownTaskState.IN_PROGRESS -> false
            null -> null
        }
}

sealed interface MarkdownBlock {
    val id: Int

    data class Heading(override val id: Int, val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(override val id: Int, val text: String) : MarkdownBlock
    data class CodeBlock(
        override val id: Int,
        val language: String,
        val code: String,
        val isClosed: Boolean
    ) : MarkdownBlock

    data class MathBlock(override val id: Int, val expression: String) : MarkdownBlock
    data class Blockquote(
        override val id: Int,
        val alert: MarkdownAlertKind?,
        val lines: List<String>
    ) : MarkdownBlock

    data class BulletList(override val id: Int, val items: List<MarkdownListItem>) : MarkdownBlock
    data class Table(
        override val id: Int,
        val headers: List<String>,
        val alignments: List<MarkdownColumnAlignment>,
        val rows: List<List<String>>
    ) : MarkdownBlock

    data class Image(override val id: Int, val alt: String, val url: String) : MarkdownBlock
    data class ThematicBreak(override val id: Int) : MarkdownBlock
}

/**
 * 流式安全 Markdown 块级解析器（对应 iOS 最新 MarkdownBlockParser）：
 * 含 LRU 缓存、三态任务列表、独立图片块、单行 $$$$ 保护、GFM 短分隔线与转义竖线支持。
 */
object MarkdownBlockParser {
    private const val MAX_CACHE_ENTRIES = 96
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, List<MarkdownBlock>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MarkdownBlock>>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    fun parse(source: String, cacheResult: Boolean = true): List<MarkdownBlock> {
        if (source.isEmpty()) return emptyList()
        synchronized(cacheLock) {
            cache[source]?.let { return it }
        }

        val normalized = source.replace("\r\n", "\n").replace("\r", "\n")
        val lines = normalized.split("\n")

        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0
        var nextId = 0

        fun makeId(): Int = nextId++

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // 1. 跳过空行
            if (trimmed.isEmpty()) {
                i += 1
                continue
            }

            // 2. 围栏代码块（支持列表缩进后中断出来的代码块，自动剥离公共缩进）
            val fence = detectCodeFence(line)
            if (fence != null) {
                val codeLines = mutableListOf<String>()
                i += 1
                var closed = false
                while (i < lines.size) {
                    if (isClosingFence(lines[i], fence.marker, fence.count)) {
                        closed = true
                        i += 1
                        break
                    }
                    codeLines.add(stripLeadingIndent(lines[i], fence.indentSpaces))
                    i += 1
                }
                blocks.add(
                    MarkdownBlock.CodeBlock(
                        id = makeId(),
                        language = fence.language,
                        code = codeLines.joinToString("\n"),
                        isClosed = closed
                    )
                )
                continue
            }

            // 3. 块级数学公式 ($$ ... $$)，严格校验防止单行 $$$$ 或未闭合货币符号误吞后续全文
            if (trimmed.startsWith("$$")) {
                if (trimmed == "$$$$") {
                    i += 1
                    continue
                }
                if (trimmed.length > 4 && trimmed.endsWith("$$")) {
                    val inner = trimmed.drop(2).dropLast(2).trim()
                    blocks.add(MarkdownBlock.MathBlock(id = makeId(), expression = inner))
                    i += 1
                    continue
                }
                // 仅当开启行为纯 "$$" 或同行剩余不含再次出现的 "$$" 且后续能找到闭合 "$$" 时才按块公式解析
                val firstRemainder = trimmed.drop(2).trim()
                val closingIdx = findClosingMathFence(lines, i + 1)
                if (trimmed == "$$" || closingIdx != null) {
                    val mathLines = mutableListOf<String>()
                    if (firstRemainder.isNotEmpty()) mathLines.add(firstRemainder)
                    i += 1
                    while (i < lines.size) {
                        val curTrimmed = lines[i].trim()
                        if (curTrimmed.endsWith("$$")) {
                            val before = curTrimmed.dropLast(2).trim()
                            if (before.isNotEmpty()) mathLines.add(before)
                            i += 1
                            break
                        }
                        mathLines.add(lines[i])
                        i += 1
                    }
                    blocks.add(MarkdownBlock.MathBlock(id = makeId(), expression = mathLines.joinToString("\n")))
                    continue
                }
            }

            // 4. 分割线
            if (isThematicBreak(trimmed)) {
                blocks.add(MarkdownBlock.ThematicBreak(id = makeId()))
                i += 1
                continue
            }

            // 5. 独立图片块 ![alt](url)
            val img = parseStandaloneImage(trimmed)
            if (img != null) {
                blocks.add(MarkdownBlock.Image(id = makeId(), alt = img.first, url = img.second))
                i += 1
                continue
            }

            // 6. ATX 标题
            val heading = parseHeading(trimmed)
            if (heading != null) {
                blocks.add(MarkdownBlock.Heading(id = makeId(), level = heading.first, text = heading.second))
                i += 1
                continue
            }

            // 7. GFM 表格（严格校验表头与分隔行列数一致）
            if (i + 1 < lines.size && line.contains("|")) {
                val alignments = parseTableSeparator(lines[i + 1])
                if (alignments != null) {
                    val headers = splitTableRow(line)
                    if (headers.size == alignments.size && headers.isNotEmpty()) {
                        i += 2
                        val rows = mutableListOf<List<String>>()
                        while (i < lines.size) {
                            val rowLine = lines[i]
                            val rowTrimmed = rowLine.trim()
                            if (rowTrimmed.isEmpty() ||
                                !rowLine.contains("|") ||
                                detectCodeFence(rowLine) != null ||
                                parseHeading(rowTrimmed) != null ||
                                rowTrimmed.startsWith(">") ||
                                isThematicBreak(rowTrimmed)
                            ) break
                            val cells = splitTableRow(rowLine).toMutableList()
                            while (cells.size < headers.size) cells.add("")
                            rows.add(cells.take(headers.size))
                            i += 1
                        }
                        blocks.add(
                            MarkdownBlock.Table(
                                id = makeId(),
                                headers = headers,
                                alignments = alignments,
                                rows = rows
                            )
                        )
                        continue
                    }
                }
            }

            // 8. 引用块 / GitHub Alert
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size) {
                    val qTrimmed = lines[i].trim()
                    if (!qTrimmed.startsWith(">")) break
                    var content = qTrimmed.drop(1)
                    if (content.startsWith(" ")) content = content.drop(1)
                    quoteLines.add(content)
                    i += 1
                }

                var alertKind: MarkdownAlertKind? = null
                if (quoteLines.isNotEmpty()) {
                    val first = quoteLines[0]
                    val upper = first.trim().uppercase()
                    for (kind in MarkdownAlertKind.entries) {
                        val tag = "[!${kind.rawValue}]"
                        if (upper.startsWith(tag)) {
                            alertKind = kind
                            val remainder = first.trim().drop(tag.length).trim()
                            quoteLines.removeAt(0)
                            if (remainder.isNotEmpty()) {
                                quoteLines.add(0, remainder)
                            }
                            break
                        }
                    }
                }
                blocks.add(MarkdownBlock.Blockquote(id = makeId(), alert = alertKind, lines = quoteLines))
                continue
            }

            // 9. 列表（遇到缩进代码块 / 引用 / 公式 / 表格 / 分割线立即中断，交由主循环独立成块）
            if (parseListLine(line, 0) != null) {
                val items = mutableListOf<MarkdownListItem>()
                var itemCounter = 0
                while (i < lines.size) {
                    val curLine = lines[i]
                    val curTrimmed = curLine.trim()
                    val parsed = parseListLine(curLine, itemCounter)
                    if (parsed != null) {
                        items.add(parsed)
                        itemCounter += 1
                        i += 1
                    } else if (curTrimmed.isEmpty()) {
                        break
                    } else if (detectCodeFence(curLine) != null ||
                        curTrimmed.startsWith(">") ||
                        curTrimmed.startsWith("$$") ||
                        isThematicBreak(curTrimmed) ||
                        parseStandaloneImage(curTrimmed) != null ||
                        parseHeading(curTrimmed) != null ||
                        (i + 1 < lines.size && curLine.contains("|") && parseTableSeparator(lines[i + 1]) != null)
                    ) {
                        break
                    } else if ((curLine.startsWith("  ") || curLine.startsWith("\t")) && items.isNotEmpty()) {
                        val last = items.removeAt(items.lastIndex)
                        items.add(last.copy(text = last.text + "\n" + curTrimmed))
                        i += 1
                    } else {
                        break
                    }
                }
                blocks.add(MarkdownBlock.BulletList(id = makeId(), items = items))
                continue
            }

            // 10. 普通段落
            val paragraphLines = mutableListOf(line)
            i += 1
            while (i < lines.size) {
                val nextLine = lines[i]
                val nextTrimmed = nextLine.trim()
                if (nextTrimmed.isEmpty() ||
                    detectCodeFence(nextLine) != null ||
                    nextTrimmed == "$$" ||
                    (nextTrimmed.startsWith("$$") && nextTrimmed.length > 4 && nextTrimmed.endsWith("$$")) ||
                    isThematicBreak(nextTrimmed) ||
                    parseStandaloneImage(nextTrimmed) != null ||
                    parseHeading(nextTrimmed) != null ||
                    nextTrimmed.startsWith(">") ||
                    parseListLine(nextLine, 0) != null ||
                    (i + 1 < lines.size && nextLine.contains("|") && parseTableSeparator(lines[i + 1]) != null)
                ) {
                    break
                }
                paragraphLines.add(nextLine)
                i += 1
            }
            blocks.add(MarkdownBlock.Paragraph(id = makeId(), text = paragraphLines.joinToString("\n")))
        }

        if (cacheResult) {
            synchronized(cacheLock) {
                cache[source] = blocks
            }
        }
        return blocks
    }

    private data class FenceHeader(val marker: Char, val count: Int, val language: String, val indentSpaces: Int)

    private fun countLeadingSpaces(line: String): Int {
        var spaces = 0
        for (ch in line) {
            when (ch) {
                ' ' -> spaces += 1
                '\t' -> spaces += 4
                else -> break
            }
        }
        return spaces
    }

    private fun stripLeadingIndent(line: String, maxSpaces: Int): String {
        if (maxSpaces <= 0 || line.isEmpty()) return line
        var removed = 0
        var idx = 0
        while (idx < line.length && removed < maxSpaces) {
            when (line[idx]) {
                ' ' -> {
                    removed += 1
                    idx += 1
                }
                '\t' -> {
                    removed += 4
                    idx += 1
                }
                else -> break
            }
        }
        return line.substring(idx)
    }

    private fun detectCodeFence(line: String): FenceHeader? {
        val indent = countLeadingSpaces(line)
        val trimmed = line.trim()
        val first = trimmed.firstOrNull() ?: return null
        if (first != '`' && first != '~') return null
        var count = 0
        for (ch in trimmed) {
            if (ch == first) count += 1 else break
        }
        if (count < 3) return null
        val rest = trimmed.drop(count).trim()
        if (first == '`' && rest.contains('`')) return null
        val rawLang = rest.split(Regex("[\\s{:,]")).firstOrNull().orEmpty().trim()
        return FenceHeader(first, count, rawLang, indent)
    }

    private fun isClosingFence(line: String, marker: Char, minCount: Int): Boolean {
        val trimmed = line.trim()
        if (trimmed.length < minCount) return false
        return trimmed.all { it == marker }
    }

    private fun findClosingMathFence(lines: List<String>, startIndex: Int): Int? {
        var idx = startIndex
        while (idx < lines.size) {
            val t = lines[idx].trim()
            if (t.endsWith("$$")) return idx
            idx += 1
        }
        return null
    }

    private fun isThematicBreak(trimmed: String): Boolean {
        val compact = trimmed.replace(" ", "").replace("\t", "")
        if (compact.length < 3) return false
        val first = compact.first()
        if (first != '-' && first != '*' && first != '_') return false
        return compact.all { it == first }
    }

    private fun parseStandaloneImage(trimmed: String): Pair<String, String>? {
        if (!trimmed.startsWith("![") || !trimmed.endsWith(")")) return null
        // 平衡括号扫描 alt [...] 与 url (...)
        var altDepth = 0
        var closeBracket = -1
        var idx = 1
        while (idx < trimmed.length) {
            when (trimmed[idx]) {
                '\\' -> idx += 2
                '[' -> {
                    altDepth += 1
                    idx += 1
                }
                ']' -> {
                    altDepth -= 1
                    if (altDepth == 0) {
                        closeBracket = idx
                        break
                    }
                    idx += 1
                }
                else -> idx += 1
            }
        }
        if (closeBracket < 2 || closeBracket + 1 >= trimmed.length || trimmed[closeBracket + 1] != '(') return null

        var parenDepth = 0
        var closeParen = -1
        idx = closeBracket + 1
        while (idx < trimmed.length) {
            when (trimmed[idx]) {
                '\\' -> idx += 2
                '(' -> {
                    parenDepth += 1
                    idx += 1
                }
                ')' -> {
                    parenDepth -= 1
                    if (parenDepth == 0) {
                        closeParen = idx
                        break
                    }
                    idx += 1
                }
                else -> idx += 1
            }
        }
        if (closeParen != trimmed.length - 1) return null

        val alt = trimmed.substring(2, closeBracket)
        var rawTarget = trimmed.substring(closeBracket + 2, closeParen).trim()
        if (rawTarget.isEmpty() || rawTarget.contains('\n')) return null

        val cleanedUrl = if (rawTarget.startsWith("<")) {
            val endAngle = rawTarget.indexOf('>')
            if (endAngle <= 1) return null
            rawTarget.substring(1, endAngle).trim()
        } else {
            // 剥离尾部可选 "title" 或 'title'
            val quoteIdx = rawTarget.indexOfFirst { it == '"' || it == '\'' }
            if (quoteIdx > 0 && rawTarget[quoteIdx - 1].isWhitespace()) {
                rawTarget.substring(0, quoteIdx).trim()
            } else {
                rawTarget
            }
        }
        if (cleanedUrl.isEmpty()) return null
        if (!cleanedUrl.startsWith("file://") && !cleanedUrl.startsWith("/") && cleanedUrl.contains(" ")) return null
        return alt to cleanedUrl
    }

    private fun parseHeading(trimmed: String): Pair<Int, String>? {
        var level = 0
        for (ch in trimmed) {
            if (ch == '#') level += 1 else break
        }
        if (level !in 1..6) return null
        val rem = trimmed.drop(level)
        if (rem.isEmpty() || (rem[0] != ' ' && rem[0] != '\t')) return null
        var title = rem.drop(1).trim()
        // 剥离 ATX 尾随可选闭合井号（如 "## 标题 ##"）
        if (title.endsWith("#")) {
            val stripped = title.trimEnd('#')
            if (stripped.isEmpty() || stripped.last().isWhitespace()) {
                title = stripped.trim()
            }
        }
        return level to title
    }

    private fun parseTableSeparator(line: String): List<MarkdownColumnAlignment>? {
        if (!line.contains("|")) return null
        val cells = splitTableRow(line)
        if (cells.isEmpty()) return null
        val alignments = mutableListOf<MarkdownColumnAlignment>()
        for (raw in cells) {
            val cell = raw.trim()
            if (cell.isEmpty()) return null
            val startsColon = cell.startsWith(":")
            val endsColon = cell.endsWith(":")
            val core = cell.trim(':')
            if (core.isEmpty() || !core.all { it == '-' }) return null
            alignments.add(
                when {
                    startsColon && endsColon -> MarkdownColumnAlignment.CENTER
                    endsColon -> MarkdownColumnAlignment.TRAILING
                    else -> MarkdownColumnAlignment.LEADING
                }
            )
        }
        return alignments
    }

    private fun isTrailingPipeEscaped(s: String): Boolean {
        if (!s.endsWith("|")) return false
        var backslashes = 0
        var idx = s.length - 2
        while (idx >= 0 && s[idx] == '\\') {
            backslashes += 1
            idx -= 1
        }
        return backslashes % 2 == 1
    }

    /** 逐字符拆表行，正确处理 \\| 奇偶性、反引号内 `a|b`，并防护未闭合反引号吞列 */
    private fun splitTableRow(line: String): List<String> {
        var working = line.trim()
        if (working.startsWith("|")) working = working.drop(1)
        if (working.endsWith("|") && !isTrailingPipeEscaped(working)) working = working.dropLast(1)

        fun splitInternal(respectBackticks: Boolean): Pair<List<String>, Boolean> {
            val cells = mutableListOf<String>()
            val buf = StringBuilder()
            var inCode = false
            var i = 0
            val n = working.length
            while (i < n) {
                val ch = working[i]
                if (ch == '\\' && i + 1 < n) {
                    val next = working[i + 1]
                    if (next == '|') {
                        buf.append('|')
                        i += 2
                        continue
                    }
                    if (next == '\\') {
                        buf.append("\\\\")
                        i += 2
                        continue
                    }
                }
                if (respectBackticks && ch == '`') {
                    inCode = !inCode
                    buf.append(ch)
                    i += 1
                    continue
                }
                if (ch == '|' && !inCode) {
                    cells.add(buf.toString().trim())
                    buf.setLength(0)
                    i += 1
                    continue
                }
                buf.append(ch)
                i += 1
            }
            cells.add(buf.toString().trim())
            return cells to inCode
        }

        val (firstPass, danglingCode) = splitInternal(respectBackticks = true)
        return if (danglingCode) splitInternal(respectBackticks = false).first else firstPass
    }

    private fun parseListLine(line: String, index: Int): MarkdownListItem? {
        var leadingSpaces = 0
        for (ch in line) {
            when (ch) {
                ' ' -> leadingSpaces += 1
                '\t' -> leadingSpaces += 2
                else -> break
            }
        }
        val indentLevel = minOf(4, leadingSpaces / 2)
        val trimmed = line.trim()

        if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")) {
            val body = trimmed.drop(2)
            if (body.startsWith("[x] ") || body.startsWith("[X] ")) {
                return MarkdownListItem(index, indentLevel, null, MarkdownTaskState.CHECKED, body.drop(4))
            }
            if (body.startsWith("[/] ") || body.startsWith("[>] ")) {
                return MarkdownListItem(index, indentLevel, null, MarkdownTaskState.IN_PROGRESS, body.drop(4))
            }
            if (body.startsWith("[ ] ")) {
                return MarkdownListItem(index, indentLevel, null, MarkdownTaskState.UNCHECKED, body.drop(4))
            }
            return MarkdownListItem(index, indentLevel, null, null, body)
        }

        val digits = buildString {
            for (ch in trimmed) {
                if (ch.isDigit()) append(ch) else break
            }
        }
        if (digits.isNotEmpty() && digits.length <= 9) {
            val num = digits.toIntOrNull()
            val rest = trimmed.drop(digits.length)
            if (num != null && (rest.startsWith(". ") || rest.startsWith(") "))) {
                return MarkdownListItem(index, indentLevel, num, null, rest.drop(2))
            }
        }
        return null
    }
}
