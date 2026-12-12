import SwiftUI
import CryptoKit

private final class HighlightedAttrBox: NSObject {
    let attributed: AttributedString
    init(_ attributed: AttributedString) {
        self.attributed = attributed
    }
}

/// 纯原生多语言语法高亮器（对齐电脑版 Antigravity Prism 配色，带内存缓存、支持块注释与 Diff 着色）
enum SyntaxHighlighter {
    nonisolated(unsafe) private static let cache: NSCache<NSString, HighlightedAttrBox> = {
        let c = NSCache<NSString, HighlightedAttrBox>()
        c.countLimit = 140
        return c
    }()

    struct Palette {
        let plain: Color
        let keyword: Color
        let string: Color
        let comment: Color
        let number: Color
        let typeName: Color
        let diffAdd: Color
        let diffDel: Color
        let diffHunk: Color

        static func forScheme(_ scheme: ColorScheme) -> Palette {
            if scheme == .dark {
                // 对齐电脑版 Dark Okaidia 风格
                return Palette(
                    plain: Color(hex: 0xF4F4F6),
                    keyword: Color(hex: 0x66D9EF),
                    string: Color(hex: 0xA6E22E),
                    comment: Color(hex: 0x8292A2),
                    number: Color(hex: 0xAE81FF),
                    typeName: Color(hex: 0xE6DB74),
                    diffAdd: Color(hex: 0x66E87B),
                    diffDel: Color(hex: 0xF59182),
                    diffHunk: Color(hex: 0x6AA9F2)
                )
            } else {
                // 对齐电脑版 Light Prism 风格
                return Palette(
                    plain: Color(hex: 0x1E2028),
                    keyword: Color(hex: 0x0077AA),
                    string: Color(hex: 0x5C8A00),
                    comment: Color(hex: 0x708090),
                    number: Color(hex: 0x990055),
                    typeName: Color(hex: 0xDD4A68),
                    diffAdd: Color(hex: 0x1E8638),
                    diffDel: Color(hex: 0xCF222E),
                    diffHunk: Color(hex: 0x2F75C3)
                )
            }
        }
    }

    static func highlight(code: String, language: String, colorScheme: ColorScheme, cacheResult: Bool = true) -> AttributedString {
        let lang = normalizeLanguage(language)
        if cacheResult {
            let key = cacheKey(code: code, language: lang, colorScheme: colorScheme)
            if let hit = cache.object(forKey: key) {
                return hit.attributed
            }
            let result = highlightUncached(code: code, language: lang, colorScheme: colorScheme)
            cache.setObject(HighlightedAttrBox(result), forKey: key)
            return result
        }
        return highlightUncached(code: code, language: lang, colorScheme: colorScheme)
    }

    private static func normalizeLanguage(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return trimmed.split(whereSeparator: { $0 == ":" || $0 == "{" || $0 == "," }).first.map(String.init) ?? trimmed
    }

    private static func cacheKey(code: String, language: String, colorScheme: ColorScheme) -> NSString {
        let digest = SHA256.hash(data: Data(code.utf8))
        let hex = digest.map { String(format: "%02x", $0) }.joined()
        return "\(language)|\(colorScheme == .dark ? "d" : "l")|\(code.utf8.count)|\(hex)" as NSString
    }

    static func highlightLineSingle(_ line: String, language: String, colorScheme: ColorScheme) -> AttributedString {
        var inBlockComment = false
        return highlightLineSingle(line, language: language, colorScheme: colorScheme, inBlockComment: &inBlockComment)
    }

    static func highlightLineSingle(
        _ line: String,
        language: String,
        colorScheme: ColorScheme,
        inBlockComment: inout Bool
    ) -> AttributedString {
        let palette = Palette.forScheme(colorScheme)
        let lang = language.lowercased()
        let keywords = keywordSet(for: lang)
        return highlightLine(line, lang: lang, keywords: keywords, palette: palette, inBlockComment: &inBlockComment)
    }

    /// 逐行高亮并维护跨行 `/* ... */` 块注释状态（供代码文件预览与 Diff 审查使用）
    static func highlightLines(_ lines: [String], language: String, colorScheme: ColorScheme) -> [AttributedString] {
        let palette = Palette.forScheme(colorScheme)
        let lang = language.lowercased()
        let keywords = keywordSet(for: lang)
        let isDiff = lang == "diff" || lang == "patch" || lang.hasPrefix("diff:")
        var inBlockComment = false
        var output: [AttributedString] = []
        output.reserveCapacity(lines.count)

        for rawLine in lines {
            let line = rawLine.isEmpty ? " " : rawLine
            if isDiff {
                var attr = AttributedString(line)
                if line.hasPrefix("+") && !line.hasPrefix("+++") {
                    attr.foregroundColor = palette.diffAdd
                } else if line.hasPrefix("-") && !line.hasPrefix("---") {
                    attr.foregroundColor = palette.diffDel
                } else if line.hasPrefix("@@") {
                    attr.foregroundColor = palette.diffHunk
                } else {
                    attr.foregroundColor = palette.plain
                }
                output.append(attr)
            } else {
                output.append(highlightLine(line, lang: lang, keywords: keywords, palette: palette, inBlockComment: &inBlockComment))
            }
        }
        return output
    }

    private static func highlightUncached(code: String, language lang: String, colorScheme: ColorScheme) -> AttributedString {
        let palette = Palette.forScheme(colorScheme)
        let keywords = keywordSet(for: lang)
        let isDiff = lang == "diff" || lang == "patch" || lang.hasPrefix("diff:")

        var result = AttributedString()
        let lines = code.components(separatedBy: "\n")
        var inBlockComment = false

        for (lineIdx, line) in lines.enumerated() {
            if lineIdx > 0 {
                result.append(AttributedString("\n"))
            }
            if isDiff {
                var attr = AttributedString(line)
                if line.hasPrefix("+") && !line.hasPrefix("+++") {
                    attr.foregroundColor = palette.diffAdd
                } else if line.hasPrefix("-") && !line.hasPrefix("---") {
                    attr.foregroundColor = palette.diffDel
                } else if line.hasPrefix("@@") {
                    attr.foregroundColor = palette.diffHunk
                } else {
                    attr.foregroundColor = palette.plain
                }
                result.append(attr)
            } else {
                result.append(highlightLine(line, lang: lang, keywords: keywords, palette: palette, inBlockComment: &inBlockComment))
            }
        }
        return result
    }

    private static func highlightLine(
        _ line: String,
        lang: String,
        keywords: Set<String>,
        palette: Palette,
        inBlockComment: inout Bool
    ) -> AttributedString {
        var out = AttributedString()
        let chars = Array(line)
        var i = 0

        func emit(_ text: String, color: Color, bold: Bool = false) {
            var attr = AttributedString(text)
            attr.foregroundColor = color
            if bold {
                attr.font = .system(size: 13, weight: .semibold, design: .monospaced)
            }
            out.append(attr)
        }

        let isPlainText = ["", "text", "txt", "plain", "plaintext", "markdown", "md", "log", "output", "csv"].contains(lang)
        if isPlainText {
            var attr = AttributedString(line)
            attr.foregroundColor = palette.plain
            return attr
        }

        let usesHashComment = ["python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "ruby", "rb", "toml", "dockerfile", "makefile", "ini", "env", "perl", "r"].contains(lang)
        let usesDashComment = ["sql", "lua", "haskell"].contains(lang)
        let usesSlashComment = ["swift", "kotlin", "kt", "kts", "java", "js", "javascript", "ts", "typescript", "tsx", "jsx", "c", "h", "cpp", "cc", "hpp", "objc", "m", "mm", "go", "golang", "rust", "rs", "cs", "csharp", "dart", "php", "scala", "groovy", "css", "scss", "less", "jsonc"].contains(lang)
        let usesCBlockComment = usesSlashComment || lang == "sql"
        let isPython = (lang == "python" || lang == "py")
        let isRust = (lang == "rust" || lang == "rs")

        while i < chars.count {
            if inBlockComment {
                var j = i
                var closed = false
                while j + 1 < chars.count {
                    if chars[j] == "*" && chars[j + 1] == "/" {
                        j += 2
                        closed = true
                        break
                    }
                    j += 1
                }
                if closed {
                    emit(String(chars[i..<j]), color: palette.comment)
                    inBlockComment = false
                    i = j
                    continue
                } else {
                    emit(String(chars[i...]), color: palette.comment)
                    break
                }
            }

            let ch = chars[i]

            // C 风格块注释 /* ... */（仅在支持块注释的语言中启用，绝不误伤日志路径 /Users/*）
            if usesCBlockComment && ch == "/" && i + 1 < chars.count && chars[i + 1] == "*" {
                var j = i + 2
                var closed = false
                while j + 1 < chars.count {
                    if chars[j] == "*" && chars[j + 1] == "/" {
                        j += 2
                        closed = true
                        break
                    }
                    j += 1
                }
                if closed {
                    emit(String(chars[i..<j]), color: palette.comment)
                    i = j
                    continue
                } else {
                    inBlockComment = true
                    emit(String(chars[i...]), color: palette.comment)
                    break
                }
            }

            // 单行注释（仅在支持 // 的语言中启用，防止误伤 Bash/YAML 中的 https:// 或 Python 整除 //）
            if usesSlashComment && ch == "/" && i + 1 < chars.count && chars[i + 1] == "/" {
                emit(String(chars[i...]), color: palette.comment)
                break
            }
            if usesHashComment && ch == "#" {
                emit(String(chars[i...]), color: palette.comment)
                break
            }
            if usesDashComment && ch == "-" && i + 1 < chars.count && chars[i + 1] == "-" {
                emit(String(chars[i...]), color: palette.comment)
                break
            }

            // Python 三引号字符串
            if isPython && (ch == "\"" || ch == "'") && i + 2 < chars.count && chars[i + 1] == ch && chars[i + 2] == ch {
                let q = ch
                var j = i + 3
                while j + 2 < chars.count {
                    if chars[j] == "\\" && j + 1 < chars.count {
                        j += 2
                        continue
                    }
                    if chars[j] == q && chars[j + 1] == q && chars[j + 2] == q {
                        j += 3
                        break
                    }
                    j += 1
                }
                if j + 2 >= chars.count && !(j >= 3 && j <= chars.count && chars[j - 1] == q && chars[j - 2] == q && chars[j - 3] == q) {
                    j = chars.count
                }
                emit(String(chars[i..<j]), color: palette.string)
                i = j
                continue
            }

            // 字符串字面量（防护 Rust 生命周期 'a 与英文撇号 don't）
            if ch == "\"" || ch == "'" || ch == "`" {
                let isApostropheInWord = (ch == "'" && i > 0 && chars[i - 1].isLetter)
                let isRustLifetime = (ch == "'" && isRust && i + 1 < chars.count && (chars[i + 1].isLetter || chars[i + 1] == "_") && (i + 2 >= chars.count || chars[i + 2] != "'"))
                if !isApostropheInWord && !isRustLifetime {
                    let quote = ch
                    var j = i + 1
                    while j < chars.count {
                        if chars[j] == "\\" && j + 1 < chars.count {
                            j += 2
                            continue
                        }
                        if chars[j] == quote {
                            j += 1
                            break
                        }
                        j += 1
                    }
                    emit(String(chars[i..<j]), color: palette.string)
                    i = j
                    continue
                }
            }

            // 数字字面量（仅 0x/0X 前缀允许十六进制字母，不再把 10em / 3d / 100ms 里的字母误染）
            if ch.isNumber {
                var j = i + 1
                let isHex = (ch == "0" && j < chars.count && (chars[j] == "x" || chars[j] == "X"))
                if isHex {
                    j += 1
                    while j < chars.count && (chars[j].isHexDigit || chars[j] == "_") {
                        j += 1
                    }
                } else {
                    while j < chars.count && (chars[j].isNumber || chars[j] == "." || chars[j] == "_") {
                        j += 1
                    }
                }
                emit(String(chars[i..<j]), color: palette.number)
                i = j
                continue
            }

            // 标识符 / 关键字 / 类型 / 注解
            if ch.isLetter || ch == "_" || ch == "@" {
                var j = i + 1
                while j < chars.count && (chars[j].isLetter || chars[j].isNumber || chars[j] == "_") {
                    j += 1
                }
                let word = String(chars[i..<j])
                if word.hasPrefix("@") {
                    emit(word, color: palette.keyword)
                } else if keywords.contains(word) {
                    emit(word, color: palette.keyword, bold: true)
                } else if let first = word.first, first.isUppercase, word.count > 1 {
                    emit(word, color: palette.typeName)
                } else {
                    emit(word, color: palette.plain)
                }
                i = j
                continue
            }

            // 其他符号聚合输出
            var j = i + 1
            while j < chars.count {
                let next = chars[j]
                if next.isLetter || next.isNumber || next == "_" || next == "@" || next == "\"" || next == "'" || next == "`" || next == "/" || next == "#" || next == "-" {
                    break
                }
                j += 1
            }
            emit(String(chars[i..<j]), color: palette.plain)
            i = j
        }

        return out
    }

    private static func keywordSet(for lang: String) -> Set<String> {
        switch lang {
        case "swift":
            return ["import", "struct", "class", "enum", "actor", "protocol", "extension", "func", "var", "let", "if", "else", "guard", "switch", "case", "default", "for", "in", "while", "repeat", "return", "throw", "throws", "try", "catch", "async", "await", "public", "private", "fileprivate", "internal", "open", "static", "final", "nonisolated", "some", "any", "true", "false", "nil", "self", "Self", "init", "deinit", "where"]
        case "python", "py":
            return ["import", "from", "as", "def", "class", "async", "await", "if", "elif", "else", "for", "in", "while", "return", "yield", "try", "except", "finally", "raise", "with", "pass", "break", "continue", "lambda", "and", "or", "not", "is", "True", "False", "None", "self"]
        case "ts", "typescript", "js", "javascript", "tsx", "jsx":
            return ["import", "export", "from", "const", "let", "var", "function", "class", "interface", "type", "enum", "async", "await", "return", "if", "else", "switch", "case", "for", "of", "in", "while", "try", "catch", "finally", "throw", "new", "true", "false", "null", "undefined", "this", "extends", "implements", "public", "private", "readonly"]
        case "bash", "sh", "zsh", "shell":
            return ["if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "case", "esac", "function", "export", "local", "echo", "exit", "return", "set", "cd", "curl", "git", "xcodebuild", "swift", "python3"]
        case "json":
            return ["true", "false", "null"]
        case "sql":
            return ["SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "CREATE", "TABLE", "INDEX", "JOIN", "LEFT", "RIGHT", "INNER", "ON", "GROUP", "BY", "ORDER", "LIMIT", "AND", "OR", "NOT", "NULL", "AS", "select", "from", "where", "join", "order", "by", "limit"]
        case "go", "golang":
            return ["package", "import", "func", "type", "struct", "interface", "var", "const", "if", "else", "switch", "case", "for", "range", "return", "go", "defer", "chan", "select", "map", "true", "false", "nil"]
        case "rust", "rs":
            return ["fn", "let", "mut", "pub", "struct", "enum", "impl", "trait", "for", "in", "if", "else", "match", "while", "loop", "return", "async", "await", "use", "mod", "crate", "self", "Self", "true", "false", "Some", "None", "Ok", "Err"]
        case "kotlin", "kt", "kts":
            return ["package", "import", "class", "data", "sealed", "object", "interface", "fun", "val", "var", "if", "else", "when", "for", "while", "return", "suspend", "private", "public", "internal", "override", "true", "false", "null", "this"]
        default:
            return ["if", "else", "for", "while", "return", "func", "function", "def", "class", "struct", "var", "let", "const", "import", "async", "await", "true", "false", "null", "nil"]
        }
    }
}
