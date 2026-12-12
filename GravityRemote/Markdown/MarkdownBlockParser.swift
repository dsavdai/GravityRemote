import Foundation

enum MarkdownAlertKind: String, Sendable {
    case note = "NOTE"
    case tip = "TIP"
    case important = "IMPORTANT"
    case warning = "WARNING"
    case caution = "CAUTION"

    var localizedTitle: String {
        switch self {
        case .note: return "说明"
        case .tip: return "提示"
        case .important: return "重要"
        case .warning: return "注意"
        case .caution: return "警示"
        }
    }

    var symbolName: String {
        switch self {
        case .note: return "info.circle.fill"
        case .tip: return "lightbulb.fill"
        case .important: return "exclamationmark.bubble.fill"
        case .warning: return "exclamationmark.triangle.fill"
        case .caution: return "hand.raised.fill"
        }
    }
}

enum MarkdownColumnAlignment: Sendable {
    case leading
    case center
    case trailing
}

enum MarkdownTaskState: Sendable {
    case unchecked
    case inProgress
    case checked
}

struct MarkdownListItem: Identifiable, Sendable {
    let id: Int
    let indentLevel: Int
    let orderedIndex: Int?
    let taskState: MarkdownTaskState?
    let text: String
}

enum MarkdownBlock: Identifiable, Sendable {
    case heading(id: Int, level: Int, text: String)
    case paragraph(id: Int, text: String)
    case codeBlock(id: Int, language: String, code: String, isClosed: Bool)
    case mathBlock(id: Int, expression: String)
    case blockquote(id: Int, alert: MarkdownAlertKind?, lines: [String])
    case list(id: Int, items: [MarkdownListItem])
    case table(id: Int, headers: [String], alignments: [MarkdownColumnAlignment], rows: [[String]])
    case image(id: Int, alt: String, url: String)
    case thematicBreak(id: Int)

    var id: Int {
        switch self {
        case .heading(let id, _, _),
             .paragraph(let id, _),
             .codeBlock(let id, _, _, _),
             .mathBlock(let id, _),
             .blockquote(let id, _, _),
             .list(let id, _),
             .table(let id, _, _, _),
             .image(let id, _, _),
             .thematicBreak(let id):
            return id
        }
    }
}

private final class ParsedBlocksBox: NSObject {
    let blocks: [MarkdownBlock]
    init(_ blocks: [MarkdownBlock]) {
        self.blocks = blocks
    }
}

/// 流式安全 Markdown 块级解析器（带 LRU 缓存消除流式 O(N²) 卡顿）：
/// 完整兼容未闭合代码块、公式块、GFM 表格（含短分隔线与转义竖线）、Alert 引用块、任务列表（含 [/] 进行中态）与独立图片块。
enum MarkdownBlockParser {
    nonisolated(unsafe) private static let cache: NSCache<NSString, ParsedBlocksBox> = {
        let c = NSCache<NSString, ParsedBlocksBox>()
        c.countLimit = 96
        return c
    }()

    static func parse(_ source: String, cacheResult: Bool = true) -> [MarkdownBlock] {
        guard !source.isEmpty else { return [] }
        let key = source as NSString
        if let hit = cache.object(forKey: key) {
            return hit.blocks
        }
        let parsed = parseUncached(source)
        if cacheResult {
            cache.setObject(ParsedBlocksBox(parsed), forKey: key)
        }
        return parsed
    }

    private static func parseUncached(_ source: String) -> [MarkdownBlock] {
        let normalized = source.replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
        let lines = normalized.components(separatedBy: "\n")

        var blocks: [MarkdownBlock] = []
        var i = 0
        var nextId = 0

        func makeId() -> Int {
            defer { nextId += 1 }
            return nextId
        }

        while i < lines.count {
            let line = lines[i]
            let trimmed = line.trimmingCharacters(in: .whitespaces)

            // 1. 跳过空行
            if trimmed.isEmpty {
                i += 1
                continue
            }

            // 2. 围栏代码块 (``` 或 ~~~，兼容四反引号嵌套；列表后的缩进代码块也会被主循环妥善剥离公有缩进)
            if let fence = detectCodeFence(line, allowIndented: true) {
                let language = fence.language
                let baseIndent = fence.indentCount
                var codeLines: [String] = []
                i += 1
                var closed = false
                while i < lines.count {
                    if isClosingFence(lines[i], marker: fence.marker, minCount: fence.count, maxIndent: baseIndent + 3) {
                        closed = true
                        i += 1
                        break
                    }
                    codeLines.append(stripIndent(lines[i], count: baseIndent))
                    i += 1
                }
                blocks.append(.codeBlock(id: makeId(), language: language, code: codeLines.joined(separator: "\n"), isClosed: closed))
                continue
            }

            // 3. 块级数学公式 ($$ ... $$) —— 严格防护含尾随普通文本或 Shell $$ 吞噬后文 Bug
            if trimmed.hasPrefix("$$") {
                if trimmed == "$$$$" {
                    i += 1
                    continue
                }
                if trimmed.count > 4 && trimmed.hasSuffix("$$") {
                    let inner = String(trimmed.dropFirst(2).dropLast(2)).trimmingCharacters(in: .whitespaces)
                    if !inner.contains("$$") {
                        blocks.append(.mathBlock(id: makeId(), expression: inner))
                        i += 1
                        continue
                    }
                } else if trimmed == "$$" || hasMatchingMathCloser(in: lines, from: i + 1) {
                    var mathLines: [String] = []
                    let firstRemainder = String(trimmed.dropFirst(2)).trimmingCharacters(in: .whitespaces)
                    if !firstRemainder.isEmpty {
                        mathLines.append(firstRemainder)
                    }
                    i += 1
                    while i < lines.count {
                        let curTrimmed = lines[i].trimmingCharacters(in: .whitespaces)
                        if curTrimmed == "$$" {
                            i += 1
                            break
                        }
                        if curTrimmed.hasSuffix("$$") {
                            let before = String(curTrimmed.dropLast(2)).trimmingCharacters(in: .whitespaces)
                            if !before.isEmpty { mathLines.append(before) }
                            i += 1
                            break
                        }
                        mathLines.append(lines[i])
                        i += 1
                    }
                    blocks.append(.mathBlock(id: makeId(), expression: mathLines.joined(separator: "\n")))
                    continue
                }
            }

            // 4. 分割线
            if isThematicBreak(trimmed) {
                blocks.append(.thematicBreak(id: makeId()))
                i += 1
                continue
            }

            // 5. 独立图片行 ![alt](url)
            if let img = parseStandaloneImage(trimmed) {
                blocks.append(.image(id: makeId(), alt: img.alt, url: img.url))
                i += 1
                continue
            }

            // 6. ATX 标题 (# ~ ######)
            if let heading = parseHeading(trimmed) {
                blocks.append(.heading(id: makeId(), level: heading.level, text: heading.text))
                i += 1
                continue
            }

            // 7. GFM 表格（当前行含 | 且下一行是列数匹配的合法对齐分隔线）
            if i + 1 < lines.count,
               line.contains("|"),
               let alignments = parseTableSeparator(lines[i + 1]) {
                var headers = splitTableRow(line)
                if headers.count == alignments.count {
                    i += 2
                    var rows: [[String]] = []
                    while i < lines.count {
                        let rowLine = lines[i]
                        let rowTrimmed = rowLine.trimmingCharacters(in: .whitespaces)
                        if rowTrimmed.isEmpty || !rowLine.contains("|") || detectCodeFence(rowLine, allowIndented: false) != nil {
                            break
                        }
                        var cells = splitTableRow(rowLine)
                        if cells.count > headers.count {
                            while headers.count < cells.count {
                                headers.append("")
                            }
                        }
                        while cells.count < headers.count {
                            cells.append("")
                        }
                        rows.append(cells)
                        i += 1
                    }
                    // 统一补齐先前行以防后续行新增列
                    for rIdx in rows.indices where rows[rIdx].count < headers.count {
                        rows[rIdx].append(contentsOf: Array(repeating: "", count: headers.count - rows[rIdx].count))
                    }
                    blocks.append(.table(id: makeId(), headers: headers, alignments: alignments, rows: rows))
                    continue
                }
            }

            // 8. 引用块 / GitHub Alert
            if trimmed.hasPrefix(">") {
                var quoteLines: [String] = []
                while i < lines.count {
                    let qTrimmed = lines[i].trimmingCharacters(in: .whitespaces)
                    guard qTrimmed.hasPrefix(">") else { break }
                    var content = String(qTrimmed.dropFirst())
                    if content.hasPrefix(" ") { content.removeFirst() }
                    quoteLines.append(content)
                    i += 1
                }

                var alertKind: MarkdownAlertKind?
                if let first = quoteLines.first {
                    let upper = first.trimmingCharacters(in: .whitespaces).uppercased()
                    for kind in [MarkdownAlertKind.note, .tip, .important, .warning, .caution] {
                        let tag = "[!\(kind.rawValue)]"
                        if upper.hasPrefix(tag) {
                            alertKind = kind
                            let remainder = String(first.trimmingCharacters(in: .whitespaces).dropFirst(tag.count))
                                .trimmingCharacters(in: .whitespaces)
                            quoteLines.removeFirst()
                            if !remainder.isEmpty {
                                quoteLines.insert(remainder, at: 0)
                            }
                            break
                        }
                    }
                }
                blocks.append(.blockquote(id: makeId(), alert: alertKind, lines: quoteLines))
                continue
            }

            // 9. 列表（无序、有序、任务列表；遇到缩进代码块/引用/公式/表格立即中断让主循环正确成块）
            if parseListLine(line, index: 0) != nil {
                var items: [MarkdownListItem] = []
                var itemCounter = 0
                while i < lines.count {
                    let curLine = lines[i]
                    let curTrimmed = curLine.trimmingCharacters(in: .whitespaces)
                    if curTrimmed.isEmpty {
                        break
                    }
                    if detectCodeFence(curLine, allowIndented: true) != nil
                        || curTrimmed.hasPrefix("$$")
                        || curTrimmed.hasPrefix(">")
                        || isThematicBreak(curTrimmed)
                        || (i + 1 < lines.count && curLine.contains("|") && parseTableSeparator(lines[i + 1]) != nil) {
                        break
                    }
                    if let parsedItem = parseListLine(curLine, index: itemCounter) {
                        items.append(parsedItem)
                        itemCounter += 1
                        i += 1
                    } else if curLine.hasPrefix("  ") || curLine.hasPrefix("\t"), let last = items.popLast() {
                        items.append(MarkdownListItem(
                            id: last.id,
                            indentLevel: last.indentLevel,
                            orderedIndex: last.orderedIndex,
                            taskState: last.taskState,
                            text: last.text + "\n" + curTrimmed
                        ))
                        i += 1
                    } else {
                        break
                    }
                }
                blocks.append(.list(id: makeId(), items: items))
                continue
            }

            // 10. 普通段落
            var paragraphLines: [String] = [line]
            i += 1
            while i < lines.count {
                let nextLine = lines[i]
                let nextTrimmed = nextLine.trimmingCharacters(in: .whitespaces)
                if nextTrimmed.isEmpty
                    || detectCodeFence(nextLine, allowIndented: false) != nil
                    || nextTrimmed == "$$"
                    || (nextTrimmed.hasPrefix("$$") && nextTrimmed.count > 4 && nextTrimmed.hasSuffix("$$"))
                    || isThematicBreak(nextTrimmed)
                    || parseStandaloneImage(nextTrimmed) != nil
                    || parseHeading(nextTrimmed) != nil
                    || nextTrimmed.hasPrefix(">")
                    || parseListLine(nextLine, index: 0) != nil
                    || (i + 1 < lines.count && nextLine.contains("|") && parseTableSeparator(lines[i + 1]) != nil) {
                    break
                }
                paragraphLines.append(nextLine)
                i += 1
            }
            blocks.append(.paragraph(id: makeId(), text: paragraphLines.joined(separator: "\n")))
        }

        return blocks
    }

    // MARK: - Helpers

    private static func leadingSpaceCount(_ line: String) -> Int {
        var count = 0
        for ch in line {
            if ch == " " {
                count += 1
            } else if ch == "\t" {
                count += 4
            } else {
                break
            }
        }
        return count
    }

    private static func stripIndent(_ line: String, count: Int) -> String {
        guard count > 0 else { return line }
        var remaining = count
        var idx = line.startIndex
        while idx < line.endIndex && remaining > 0 {
            if line[idx] == " " {
                remaining -= 1
                idx = line.index(after: idx)
            } else if line[idx] == "\t" {
                remaining -= min(remaining, 4)
                idx = line.index(after: idx)
            } else {
                break
            }
        }
        return String(line[idx...])
    }

    private static func hasMatchingMathCloser(in lines: [String], from startIdx: Int) -> Bool {
        guard startIdx < lines.count else { return false }
        let limit = min(lines.count, startIdx + 30)
        for j in startIdx..<limit {
            let t = lines[j].trimmingCharacters(in: .whitespaces)
            if t == "$$" || (t.hasSuffix("$$") && t.count >= 2) {
                return true
            }
        }
        return false
    }

    private static func detectCodeFence(_ rawLine: String, allowIndented: Bool) -> (marker: Character, count: Int, language: String, indentCount: Int)? {
        let indent = leadingSpaceCount(rawLine)
        if !allowIndented && indent > 3 { return nil }
        let trimmed = rawLine.trimmingCharacters(in: .whitespaces)
        guard let first = trimmed.first, first == "`" || first == "~" else { return nil }
        var count = 0
        for ch in trimmed {
            if ch == first { count += 1 } else { break }
        }
        guard count >= 3 else { return nil }
        let rest = String(trimmed.dropFirst(count)).trimmingCharacters(in: .whitespaces)
        if first == "`" && rest.contains("`") { return nil }
        let rawToken = rest.components(separatedBy: .whitespaces).first ?? ""
        // 截断如 swift:AppState.swift / ts{1-3} 等扩展元数据，保留纯语言标识
        let lang = rawToken.split(whereSeparator: { $0 == ":" || $0 == "{" || $0 == "," }).first.map(String.init) ?? rawToken
        return (first, count, lang, indent)
    }

    private static func isClosingFence(_ rawLine: String, marker: Character, minCount: Int, maxIndent: Int) -> Bool {
        if leadingSpaceCount(rawLine) > maxIndent { return false }
        let trimmed = rawLine.trimmingCharacters(in: .whitespaces)
        guard trimmed.count >= minCount else { return false }
        return trimmed.allSatisfy { $0 == marker }
    }

    private static func isThematicBreak(_ trimmed: String) -> Bool {
        let compact = trimmed.replacingOccurrences(of: " ", with: "")
        guard compact.count >= 3, let first = compact.first, first == "-" || first == "*" || first == "_" else {
            return false
        }
        return compact.allSatisfy { $0 == first }
    }

    private static func parseStandaloneImage(_ trimmed: String) -> (alt: String, url: String)? {
        guard trimmed.hasPrefix("!["), trimmed.hasSuffix(")") else { return nil }
        let chars = Array(trimmed)
        let n = chars.count
        var bracketDepth = 0
        var closeBracket: Int? = nil
        var idx = 1
        while idx < n {
            if chars[idx] == "\\" && idx + 1 < n {
                idx += 2
                continue
            }
            if chars[idx] == "[" {
                bracketDepth += 1
            } else if chars[idx] == "]" {
                bracketDepth -= 1
                if bracketDepth == 0 {
                    closeBracket = idx
                    break
                }
            }
            idx += 1
        }
        guard let cb = closeBracket, cb + 1 < n, chars[cb + 1] == "(" else { return nil }
        // 匹配对应闭合右括号，若提前结束说明该行包含多个元素（如两张图并排），不作为单图块
        var parenDepth = 0
        var closeParen: Int? = nil
        var p = cb + 1
        while p < n {
            if chars[p] == "\\" && p + 1 < n {
                p += 2
                continue
            }
            if chars[p] == "(" {
                parenDepth += 1
            } else if chars[p] == ")" {
                parenDepth -= 1
                if parenDepth == 0 {
                    closeParen = p
                    break
                }
            }
            p += 1
        }
        guard closeParen == n - 1 else { return nil }

        let alt = String(chars[2..<cb])
        var rawUrl = String(chars[(cb + 2)..<(n - 1)]).trimmingCharacters(in: .whitespaces)
        if rawUrl.hasPrefix("<"), let gt = rawUrl.firstIndex(of: ">") {
            rawUrl = String(rawUrl[rawUrl.index(after: rawUrl.startIndex)..<gt]).trimmingCharacters(in: .whitespaces)
        } else if let quoteIdx = rawUrl.firstIndex(where: { $0 == "\"" || $0 == "'" }) {
            let candidate = String(rawUrl[..<quoteIdx]).trimmingCharacters(in: .whitespaces)
            if !candidate.isEmpty {
                rawUrl = candidate
            }
        }
        guard !rawUrl.isEmpty else { return nil }
        let isLocalPath = rawUrl.hasPrefix("/") || rawUrl.hasPrefix("file://")
        if !isLocalPath && rawUrl.contains(" ") {
            return nil
        }
        return (alt, rawUrl)
    }

    private static func parseHeading(_ trimmed: String) -> (level: Int, text: String)? {
        var level = 0
        for ch in trimmed {
            if ch == "#" { level += 1 } else { break }
        }
        guard (1...6).contains(level) else { return nil }
        let remainder = trimmed.dropFirst(level)
        guard remainder.first == " " || remainder.first == "\t" else { return nil }
        var text = String(remainder.dropFirst()).trimmingCharacters(in: .whitespaces)
        // 清理行尾 ATX 闭合井号（如 `## 标题 ##`）
        while text.hasSuffix("#") {
            let stripped = text.dropLast()
            if stripped.isEmpty || stripped.last == " " || stripped.last == "\t" || stripped.last == "#" {
                text = String(stripped).trimmingCharacters(in: .whitespaces)
            } else {
                break
            }
        }
        return (level, text)
    }

    private static func parseTableSeparator(_ line: String) -> [MarkdownColumnAlignment]? {
        guard line.contains("|") else { return nil }
        let cells = splitTableRow(line)
        guard !cells.isEmpty else { return nil }
        var alignments: [MarkdownColumnAlignment] = []
        for raw in cells {
            let cell = raw.trimmingCharacters(in: .whitespaces)
            guard !cell.isEmpty else { return nil }
            let startsColon = cell.hasPrefix(":")
            let endsColon = cell.hasSuffix(":")
            let core = cell.trimmingCharacters(in: CharacterSet(charactersIn: ":"))
            guard !core.isEmpty, core.allSatisfy({ $0 == "-" }) else { return nil }
            if startsColon && endsColon {
                alignments.append(.center)
            } else if endsColon {
                alignments.append(.trailing)
            } else {
                alignments.append(.leading)
            }
        }
        return alignments
    }

    /// 正确处理转义竖线 `\|`、尾随 `\\|` 奇偶性与行内代码反引号内的 `|`（未闭合反引号不吞后续列）
    private static func splitTableRow(_ line: String) -> [String] {
        var working = line.trimmingCharacters(in: .whitespaces)
        if working.hasPrefix("|") { working.removeFirst() }
        if working.hasSuffix("|") {
            var backslashCount = 0
            var idx = working.index(before: working.endIndex)
            while idx > working.startIndex {
                idx = working.index(before: idx)
                if working[idx] == "\\" {
                    backslashCount += 1
                } else {
                    break
                }
            }
            if backslashCount % 2 == 0 {
                working.removeLast()
            }
        }

        var cells: [String] = []
        var current = ""
        let chars = Array(working)
        var i = 0
        var inCode = false

        while i < chars.count {
            let ch = chars[i]
            if ch == "\\" && i + 1 < chars.count && (chars[i + 1] == "|" || chars[i + 1] == "`") {
                current.append(chars[i + 1])
                i += 2
                continue
            }
            if ch == "`" {
                if !inCode {
                    // 仅当同行后续存在配对反引号时才进入 code 态，防止流式未闭合反引号吞并整行后续列
                    var hasCloser = false
                    var s = i + 1
                    while s < chars.count {
                        if chars[s] == "\\" && s + 1 < chars.count {
                            s += 2
                            continue
                        }
                        if chars[s] == "`" {
                            hasCloser = true
                            break
                        }
                        s += 1
                    }
                    if hasCloser {
                        inCode = true
                    }
                } else {
                    inCode = false
                }
                current.append(ch)
                i += 1
                continue
            }
            if ch == "|" && !inCode {
                cells.append(current.trimmingCharacters(in: .whitespaces))
                current = ""
                i += 1
                continue
            }
            current.append(ch)
            i += 1
        }
        cells.append(current.trimmingCharacters(in: .whitespaces))
        return cells
    }

    private static func parseListLine(_ line: String, index: Int) -> MarkdownListItem? {
        var leadingSpaces = 0
        for ch in line {
            if ch == " " {
                leadingSpaces += 1
            } else if ch == "\t" {
                leadingSpaces += 2
            } else {
                break
            }
        }
        let indentLevel = min(4, leadingSpaces / 2)
        let trimmed = line.trimmingCharacters(in: .whitespaces)

        if trimmed.hasPrefix("- ") || trimmed.hasPrefix("* ") || trimmed.hasPrefix("+ ") {
            let body = String(trimmed.dropFirst(2))
            if body.hasPrefix("[x] ") || body.hasPrefix("[X] ") {
                return MarkdownListItem(id: index, indentLevel: indentLevel, orderedIndex: nil, taskState: .checked, text: String(body.dropFirst(4)))
            }
            if body.hasPrefix("[/] ") || body.hasPrefix("[>] ") {
                return MarkdownListItem(id: index, indentLevel: indentLevel, orderedIndex: nil, taskState: .inProgress, text: String(body.dropFirst(4)))
            }
            if body.hasPrefix("[ ] ") {
                return MarkdownListItem(id: index, indentLevel: indentLevel, orderedIndex: nil, taskState: .unchecked, text: String(body.dropFirst(4)))
            }
            return MarkdownListItem(id: index, indentLevel: indentLevel, orderedIndex: nil, taskState: nil, text: body)
        }

        var digits = ""
        for ch in trimmed {
            if ch.isNumber {
                digits.append(ch)
            } else {
                break
            }
        }
        if !digits.isEmpty, let num = Int(digits) {
            let rest = trimmed.dropFirst(digits.count)
            if rest.hasPrefix(". ") || rest.hasPrefix(") ") {
                let body = String(rest.dropFirst(2))
                return MarkdownListItem(id: index, indentLevel: indentLevel, orderedIndex: num, taskState: nil, text: body)
            }
        }

        return nil
    }
}
