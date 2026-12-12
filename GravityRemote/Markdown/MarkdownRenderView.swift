import SwiftUI
import UIKit

/// 原生 Markdown 渲染视图（1:1 对齐电脑版 Antigravity 排版规范）：
/// - 精准标题/正文/行高/间距阶梯
/// - 行内 `file:///` 链接自动升级为带语言微标的圆角浅灰文件胶囊，点击触发代码预览
/// - 行内代码支持 Light 暖红 / Dark 柔金 + 原生 TextRenderer 圆角底色
/// - 代码块修复行号错位并补齐软换行与全屏查看
/// - 表格单元格完整支持行内富文本与文件胶囊
private final class InlineMarkdownCacheBox: NSObject {
    let attributed: AttributedString
    init(_ attributed: AttributedString) {
        self.attributed = attributed
    }
}

private enum InlineMarkdownCache {
    nonisolated(unsafe) static let shared: NSCache<NSString, InlineMarkdownCacheBox> = {
        let c = NSCache<NSString, InlineMarkdownCacheBox>()
        c.countLimit = 256
        return c
    }()

    static func parse(_ raw: String, cacheResult: Bool = true) -> AttributedString? {
        let key = raw as NSString
        if let hit = shared.object(forKey: key) {
            return hit.attributed
        }
        let options = AttributedString.MarkdownParsingOptions(
            interpretedSyntax: .inlineOnlyPreservingWhitespace,
            failurePolicy: .returnPartiallyParsedIfPossible
        )
        guard let parsed = try? AttributedString(markdown: raw, options: options) else {
            return nil
        }
        if cacheResult {
            shared.setObject(InlineMarkdownCacheBox(parsed), forKey: key)
        }
        return parsed
    }
}

enum MarkdownTextTone: Sendable {
    case primary
    case thinking
}

struct MarkdownRenderView: View {
    let text: String
    var showCodeLineNumbers: Bool = true
    var isStreaming: Bool = false
    var compact: Bool = false
    var tone: MarkdownTextTone = .primary
    var blockquoteDepth: Int = 0
    var onOpenFile: ((FilePreviewTarget) -> Void)? = nil
    var onOpenImage: ((String) -> Void)? = nil

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale
    @Environment(\.openURL) private var systemOpenURL

    private var bodyFontSize: CGFloat { compact ? 13.8 : 14.8 }
    private var bodyLineSpacing: CGFloat { compact ? 4.4 : 5.6 }

    /// 思考过程与正式正文都使用清晰实体色（不再发灰发虚）
    private var resolvedBodyColor: Color {
        switch tone {
        case .primary:
            return .primary
        case .thinking:
            return colorScheme == .dark ? Color(hex: 0xE4E4E7) : Color(hex: 0x27272A)
        }
    }

    var body: some View {
        let blocks = MarkdownBlockParser.parse(text, cacheResult: !isStreaming)
        VStack(alignment: .leading, spacing: compact ? 7 : 9) {
            ForEach(blocks) { block in
                render(block)
            }
        }
        .textSelection(.enabled)
        .frame(maxWidth: .infinity, alignment: .leading)
        .environment(\.openURL, OpenURLAction { url in
            if let target = FileReferenceCodec.parseInterceptURL(url) {
                onOpenFile?(target)
                return .handled
            }
            if url.scheme == "file" {
                let parsed = FileReferenceCodec.parseFileURI(url.absoluteString)
                onOpenFile?(FilePreviewTarget(
                    uri: parsed.cleanUri,
                    displayName: parsed.fileName,
                    startLine: parsed.startLine,
                    endLine: parsed.endLine
                ))
                return .handled
            }
            systemOpenURL(url)
            return .handled
        })
    }

    @ViewBuilder
    private func render(_ block: MarkdownBlock) -> some View {
        switch block {
        case .heading(_, let level, let content):
            richInlineText(content, baseFont: headingFont(for: level), baseFontSize: headingFontSize(for: level))
                .foregroundStyle(.primary)
                .padding(.top, headingTopPadding(for: level))
                .padding(.bottom, level <= 2 ? 2 : 0)

        case .paragraph(_, let content):
            richInlineText(content, baseFont: .system(size: bodyFontSize, weight: .regular), baseFontSize: bodyFontSize)
                .lineSpacing(bodyLineSpacing)
                .foregroundStyle(resolvedBodyColor)

        case .codeBlock(_, let language, let code, let isClosed):
            MarkdownCodeBlockView(
                language: language,
                code: code,
                isClosed: isClosed,
                showLineNumbers: showCodeLineNumbers
            )

        case .mathBlock(_, let expression):
            ScrollView(.horizontal, showsIndicators: false) {
                Text(expression)
                    .font(.system(size: 14.5, weight: .medium, design: .serif))
                    .foregroundStyle(.primary)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 11)
            }
            .frame(maxWidth: .infinity, alignment: .center)
            .background(
                RoundedRectangle(cornerRadius: 11, style: .continuous)
                    .fill(colorScheme == .dark ? Color.white.opacity(0.05) : Color.black.opacity(0.035))
            )

        case .blockquote(_, let alert, let lines):
            MarkdownBlockquoteView(
                alert: alert,
                lines: lines,
                showCodeLineNumbers: showCodeLineNumbers,
                isStreaming: isStreaming,
                compact: compact,
                tone: tone,
                depth: blockquoteDepth,
                onOpenFile: onOpenFile,
                onOpenImage: onOpenImage
            )

        case .list(_, let items):
            VStack(alignment: .leading, spacing: compact ? 4.5 : 6.5) {
                ForEach(items) { item in
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        if let taskState = item.taskState {
                            taskMarker(taskState)
                        } else if let ordered = item.orderedIndex {
                            Text("\(ordered).")
                                .font(.system(size: bodyFontSize - 0.5, weight: .medium, design: .rounded).monospacedDigit())
                                .foregroundStyle(.secondary)
                                .frame(minWidth: 18, alignment: .trailing)
                        } else {
                            Circle()
                                .fill(Color.primary.opacity(item.indentLevel == 0 ? 0.65 : 0.40))
                                .frame(width: item.indentLevel == 0 ? 4.5 : 4, height: item.indentLevel == 0 ? 4.5 : 4)
                                .offset(y: -2.5)
                        }

                        richInlineText(item.text, baseFont: .system(size: bodyFontSize, weight: .regular), baseFontSize: bodyFontSize)
                            .lineSpacing(bodyLineSpacing - 0.5)
                            .strikethrough(item.taskState == .checked, color: .secondary)
                            .foregroundStyle(item.taskState == .checked ? .secondary : resolvedBodyColor)
                            .opacity(item.taskState == .checked ? 0.65 : 1.0)
                    }
                    .padding(.leading, item.taskState != nil && item.indentLevel == 0 ? 0 : (4 + CGFloat(item.indentLevel) * 18))
                }
            }
            .padding(.vertical, 1)

        case .table(_, let headers, let alignments, let rows):
            MarkdownTableView(
                headers: headers,
                alignments: alignments,
                rows: rows,
                inlineBuilder: { cellText, isHeader in
                    richInlineText(
                        cellText,
                        baseFont: .system(size: 13, weight: isHeader ? .semibold : .regular),
                        baseFontSize: 13
                    )
                }
            )

        case .image(_, let alt, let url):
            MarkdownInlineImageBlock(alt: alt, urlString: url, onOpenImage: onOpenImage)

        case .thematicBreak:
            Divider()
                .overlay(colorScheme == .dark ? Color.white.opacity(0.08) : Color.black.opacity(0.08))
                .padding(.vertical, compact ? 4 : 10)
        }
    }

    @ViewBuilder
    private func taskMarker(_ state: MarkdownTaskState) -> some View {
        switch state {
        case .checked:
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 13.5))
                .foregroundStyle(Color(hex: 0x63984F))
        case .inProgress:
            Image(systemName: "clock.arrow.circlepath")
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(LiquidGlassTheme.brandBlue)
        case .unchecked:
            Image(systemName: "circle")
                .font(.system(size: 13.5))
                .foregroundStyle(.secondary)
        }
    }

    private func headingFontSize(for level: Int) -> CGFloat {
        if compact {
            return max(13, 15.5 - CGFloat(level))
        }
        switch level {
        case 1: return 20
        case 2: return 17.5
        case 3: return 15.5
        case 4: return 14.5
        default: return 14
        }
    }

    private func headingFont(for level: Int) -> Font {
        let size = headingFontSize(for: level)
        return .system(size: size, weight: level == 1 && !compact ? .bold : .semibold)
    }

    private func headingTopPadding(for level: Int) -> CGFloat {
        if compact { return 4 }
        switch level {
        case 1, 2: return 14
        case 3: return 8
        default: return 5
        }
    }

    // MARK: - Rich Inline Text with Native Rounded File Chips & Inline Code

    private func richInlineText(_ raw: String, baseFont: Font, baseFontSize: CGFloat) -> some View {
        let isDark = colorScheme == .dark
        let composed = buildComposedText(raw, isDark: isDark, baseFontSize: baseFontSize)
        return composed
            .font(baseFont)
            .textRenderer(AntigravityInlineTextRenderer(isDark: isDark))
    }

    /// 预处理行内 Markdown：
    /// 1. 严格保护反引号行内代码（支持多反引号定界）；
    /// 2. 对 `[label](file:///...)`（跳过前导 `!` 图片）中的空格与特殊字符进行百分号编码，
    ///    使整段文本可交由单一 `AttributedString(markdown:)` 统一解析，彻底消除跨文件芯片的 `**粗体**` / `*斜体*` 撕裂裸星号；
    /// 3. 保护行内数学公式 `$...$` 内部裸 `_` / `*` 不被误解析为斜体；
    /// 4. 补救中文全角标点紧邻 `**粗体**` 的 CommonMark 侧翼规则失效问题。
    private static func preprocessInlineMarkdown(_ raw: String) -> String {
        let chars = Array(raw)
        let n = chars.count
        var out = String()
        out.reserveCapacity(raw.count + 16)
        var i = 0

        while i < n {
            // 1. 保护反引号代码
            if chars[i] == "`" {
                var tickCount = 0
                var k = i
                while k < n && chars[k] == "`" {
                    tickCount += 1
                    k += 1
                }
                var search = k
                var foundEnd: Int? = nil
                while search < n {
                    if chars[search] == "`" {
                        var closeTicks = 0
                        var m = search
                        while m < n && chars[m] == "`" {
                            closeTicks += 1
                            m += 1
                        }
                        if closeTicks == tickCount {
                            foundEnd = m
                            break
                        }
                        search = m
                    } else {
                        search += 1
                    }
                }
                if let end = foundEnd {
                    out.append(contentsOf: chars[i..<end])
                    i = end
                    continue
                } else {
                    out.append(contentsOf: chars[i..<k])
                    i = k
                    continue
                }
            }

            // 2. 反斜杠转义直通
            if chars[i] == "\\" && i + 1 < n {
                out.append(chars[i])
                out.append(chars[i + 1])
                i += 2
                continue
            }

            // 3. 保护行内 LaTeX `$...$` 内部的 `_` 和 `*`（避开价格 `$100` 与 `$$`）
            if chars[i] == "$" && (i + 1 < n && chars[i + 1] != "$" && !chars[i + 1].isWhitespace) {
                var s = i + 1
                var closeIdx: Int? = nil
                while s < n {
                    if chars[s] == "\n" { break }
                    if chars[s] == "\\" && s + 1 < n {
                        s += 2
                        continue
                    }
                    if chars[s] == "$" && s > i + 1 && !chars[s - 1].isWhitespace {
                        closeIdx = s
                        break
                    }
                    s += 1
                }
                if let end = closeIdx {
                    let inner = String(chars[(i + 1)..<end])
                    let looksLikePrice = inner.allSatisfy { $0.isNumber || $0 == "." || $0 == "," }
                    if !looksLikePrice && (inner.contains("_") || inner.contains("*")) {
                        out.append("$")
                        for c in inner {
                            if c == "_" || c == "*" {
                                out.append("\\")
                            }
                            out.append(c)
                        }
                        out.append("$")
                        i = end + 1
                        continue
                    }
                }
            }

            // 4. 标准化 `[label](file://...)` URL（跳过前导 `!` 行内图片）
            if chars[i] == "[" && (i == 0 || chars[i - 1] != "!") {
                var labelEnd: Int? = nil
                var j = i + 1
                while j < n {
                    if chars[j] == "\n" { break }
                    if chars[j] == "\\" && j + 1 < n {
                        j += 2
                        continue
                    }
                    if chars[j] == "]" {
                        labelEnd = j
                        break
                    }
                    j += 1
                }
                if let lEnd = labelEnd, lEnd + 1 < n, chars[lEnd + 1] == "(" {
                    let uriStart = lEnd + 2
                    let schemePrefix = "file://"
                    if uriStart + schemePrefix.count <= n &&
                        String(chars[uriStart..<(uriStart + schemePrefix.count)]) == schemePrefix {
                        var depth = 1
                        var u = uriStart
                        var uriEnd: Int? = nil
                        while u < n {
                            if chars[u] == "\n" { break }
                            if chars[u] == "(" {
                                depth += 1
                            } else if chars[u] == ")" {
                                depth -= 1
                                if depth == 0 {
                                    uriEnd = u
                                    break
                                }
                            }
                            u += 1
                        }
                        if let uEnd = uriEnd {
                            let label = String(chars[(i + 1)..<lEnd])
                            let rawUri = String(chars[uriStart..<uEnd]).trimmingCharacters(in: .whitespaces)
                            if !label.isEmpty && !rawUri.isEmpty {
                                let encodedUri = encodeFileLinkDestination(rawUri)
                                out.append("[")
                                out.append(label)
                                out.append("](")
                                out.append(encodedUri)
                                out.append(")")
                                i = uEnd + 1
                                continue
                            }
                        }
                    }
                }
            }

            out.append(chars[i])
            i += 1
        }
        return out
    }

    private static func encodeFileLinkDestination(_ rawUri: String) -> String {
        var allowed = CharacterSet.urlPathAllowed
        allowed.insert(charactersIn: ":/#?=&%+-_.~@")
        let encoded = rawUri.addingPercentEncoding(withAllowedCharacters: allowed) ?? rawUri
        return encoded.replacingOccurrences(of: " ", with: "%20")
            .replacingOccurrences(of: "(", with: "%28")
            .replacingOccurrences(of: ")", with: "%29")
    }

    /// 平衡归约合并 `[Text]`，消除线性递归 `Text("\(out)\(next)")` 造成的深层嵌套与排版抽风
    private static func joinTexts(_ parts: [Text]) -> Text {
        guard !parts.isEmpty else { return Text("") }
        var current = parts
        while current.count > 1 {
            var next: [Text] = []
            next.reserveCapacity((current.count + 1) / 2)
            var idx = 0
            while idx < current.count {
                if idx + 1 < current.count {
                    next.append(Text("\(current[idx])\(current[idx + 1])"))
                } else {
                    next.append(current[idx])
                }
                idx += 2
            }
            current = next
        }
        return current[0]
    }

    /// 单遍解析完整行内 Markdown，再按 Run 将 `file://` 链接原地升级为圆角文件胶囊（保留外层粗斜体且图标可点）
    private func buildComposedText(_ raw: String, isDark: Bool, baseFontSize: CGFloat) -> Text {
        let prepared = Self.preprocessInlineMarkdown(raw)
        guard let attributed = InlineMarkdownCache.parse(prepared, cacheResult: !isStreaming) else {
            return Text(raw)
        }

        var parts: [Text] = []
        var groupCounter = 100
        let codeColor = isDark ? Color(hex: 0xD7BA7D) : Color(hex: 0xA31515)
        let linkColor = isDark ? Color(hex: 0x6A9FCB) : Color(hex: 0x1D588E)

        for run in attributed.runs {
            let isCode = run.inlinePresentationIntent?.contains(.code) == true
            if let link = run.link, link.scheme == "file" {
                let rawLabel = String(attributed[run.range].characters)
                let parsed = FileReferenceCodec.parseFileURI(link.absoluteString)
                let displayName = cleanChipLabel(rawLabel, fallback: parsed.fileName)
                let lineSuffix: String? = FileReferenceCodec.isMediaFile(parsed.fileName) ? nil : {
                    guard let s = parsed.startLine, s > 0 else { return nil }
                    if let e = parsed.endLine, e > s { return "#L\(s)-\(e)" }
                    return "#L\(s)"
                }()

                groupCounter += 1
                let chipGroup = groupCounter
                let iconUIImage = FileInlineIconRenderer.shared.image(
                    for: parsed.fileName,
                    isDark: isDark,
                    scale: displayScale
                )
                let interceptURL = FileReferenceCodec.makeInterceptURL(
                    uri: parsed.cleanUri,
                    displayName: parsed.fileName,
                    startLine: parsed.startLine,
                    endLine: parsed.endLine
                )

                let isBold = run.inlinePresentationIntent?.contains(.stronglyEmphasized) == true
                let spacer = Text("\u{2009}")
                let iconText = Text(Image(uiImage: iconUIImage))
                    .baselineOffset(-2.0)
                    .customAttribute(InlinePillAttribute(style: .fileChip, groupId: chipGroup))

                var nameAttr = AttributedString("\u{2009}\(displayName)")
                nameAttr.font = .system(size: compact ? 12.5 : 13.5, weight: isBold ? .semibold : .medium)
                nameAttr.foregroundColor = isDark ? .white : Color(hex: 0x0A0A0C)
                if let interceptURL {
                    nameAttr.link = interceptURL
                }
                let nameText = Text(nameAttr).customAttribute(InlinePillAttribute(style: .fileChip, groupId: chipGroup))

                var chipParts: [Text] = [iconText, nameText]
                if let lineSuffix {
                    var lineAttr = AttributedString(lineSuffix)
                    lineAttr.font = .system(size: compact ? 11.5 : 12.2, weight: .regular, design: .monospaced)
                    lineAttr.foregroundColor = isDark ? Color(hex: 0x87888F) : Color(hex: 0x71717A)
                    if let interceptURL {
                        lineAttr.link = interceptURL
                    }
                    chipParts.append(Text(lineAttr).customAttribute(InlinePillAttribute(style: .fileChip, groupId: chipGroup)))
                }
                parts.append(spacer)
                parts.append(Self.joinTexts(chipParts))
                parts.append(spacer)
                continue
            }

            var slice = AttributedString(attributed[run.range])
            if isCode {
                groupCounter += 1
                slice.font = .system(size: compact ? 12.0 : 13.0, weight: .regular, design: .monospaced)
                slice.foregroundColor = codeColor
                let codeText = Text(slice).customAttribute(InlinePillAttribute(style: .code, groupId: groupCounter))
                parts.append(Text("\u{2009}\(codeText)\u{2009}"))
            } else {
                if run.link != nil {
                    slice.foregroundColor = linkColor
                }
                if run.inlinePresentationIntent?.contains(.stronglyEmphasized) == true {
                    let isItalic = run.inlinePresentationIntent?.contains(.emphasized) == true
                    var strongFont: Font = .system(size: baseFontSize, weight: baseFontSize >= 17 ? .bold : .semibold)
                    if isItalic {
                        strongFont = strongFont.italic()
                    }
                    slice.font = strongFont
                }
                parts.append(Text(slice))
            }
        }
        return Self.joinTexts(parts)
    }

    private func cleanChipLabel(_ label: String, fallback: String) -> String {
        let stripped = label.trimmingCharacters(in: CharacterSet(charactersIn: "` "))
        if stripped.isEmpty { return fallback }
        // 若链接文本是完整绝对路径，按电脑版 TPb 规则自动收敛为文件名
        if stripped.hasPrefix("/") || stripped.hasPrefix("file://") {
            return fallback
        }
        return stripped
    }
}

// MARK: - Code Block (Fixed Line Number Alignment, Soft Wrap & Fullscreen)

private struct MarkdownCodeBlockView: View {
    let language: String
    let code: String
    let isClosed: Bool
    let showLineNumbers: Bool

    @Environment(\.colorScheme) private var colorScheme
    @State private var copied = false
    @State private var softWrap = false
    @State private var showFullScreen = false

    private let codeFontSize: CGFloat = 13
    private let codeLineSpacing: CGFloat = 4

    var body: some View {
        let lines = code.components(separatedBy: "\n")
        let isDark = colorScheme == .dark
        let bgFill = isDark ? Color.white.opacity(0.042) : Color(hex: 0x0A0A0C, alpha: 0.035)
        let headerBg = isDark ? Color.white.opacity(0.03) : Color(hex: 0x0A0A0C, alpha: 0.028)
        let borderColor = isDark ? Color.white.opacity(0.085) : Color(hex: 0x0A0A0C, alpha: 0.08)

        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Text(language.isEmpty ? "text" : language)
                    .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(.secondary)

                if !isClosed {
                    ProgressView()
                        .controlSize(.mini)
                }

                Spacer()

                Button {
                    softWrap.toggle()
                } label: {
                    Image(systemName: softWrap ? "arrow.turn.down.left" : "arrow.left.and.right")
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(softWrap ? LiquidGlassTheme.brandBlue : .secondary)
                        .frame(width: 24, height: 22)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(softWrap ? "关闭自动换行" : "开启自动换行")

                if lines.count >= 8 {
                    Button {
                        showFullScreen = true
                    } label: {
                        Image(systemName: "arrow.up.left.and.arrow.down.right")
                            .font(.system(size: 11.5, weight: .medium))
                            .foregroundStyle(.secondary)
                            .frame(width: 24, height: 22)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("全屏查看代码")
                }

                Button {
                    UIPasteboard.general.string = code
                    withAnimation(.snappy(duration: 0.2)) {
                        copied = true
                    }
                    Task {
                        try? await Task.sleep(for: .seconds(1.5))
                        withAnimation(.snappy(duration: 0.2)) {
                            copied = false
                        }
                    }
                } label: {
                    HStack(spacing: 3) {
                        Image(systemName: copied ? "checkmark" : "doc.on.doc")
                        Text(copied ? "已复制" : "复制")
                    }
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(copied ? Color(hex: 0x63984F) : .secondary)
                    .padding(.horizontal, 5)
                    .padding(.vertical, 2)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 11)
            .padding(.vertical, 6.5)
            .background(headerBg)

            Divider().opacity(0.45)

            if softWrap {
                Text(SyntaxHighlighter.highlight(code: code, language: language, colorScheme: colorScheme, cacheResult: isClosed))
                    .font(.system(size: codeFontSize, design: .monospaced))
                    .lineSpacing(codeLineSpacing)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
            } else {
                ScrollView(.horizontal, showsIndicators: true) {
                    HStack(alignment: .top, spacing: 11) {
                        if showLineNumbers && lines.count > 1 {
                            // 与正文完全一致的 13pt 字号与 4pt 行距，消除任何多行错位
                            Text((1...lines.count).map(String.init).joined(separator: "\n"))
                                .font(.system(size: codeFontSize, design: .monospaced))
                                .lineSpacing(codeLineSpacing)
                                .foregroundStyle(.tertiary)
                                .multilineTextAlignment(.trailing)
                                .padding(.leading, 10)
                                .fixedSize(horizontal: true, vertical: false)
                        }

                        Text(SyntaxHighlighter.highlight(code: code, language: language, colorScheme: colorScheme, cacheResult: isClosed))
                            .font(.system(size: codeFontSize, design: .monospaced))
                            .lineSpacing(codeLineSpacing)
                            .fixedSize(horizontal: true, vertical: false)
                            .padding(.leading, (showLineNumbers && lines.count > 1) ? 0 : 12)
                            .padding(.trailing, 14)
                    }
                    .padding(.vertical, 10)
                }
            }
        }
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(bgFill))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(borderColor, lineWidth: 0.7))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .sheet(isPresented: $showFullScreen) {
            CodeBlockFullScreenSheet(language: language, code: code)
        }
    }
}

private struct CodeBlockFullScreenSheet: View {
    let language: String
    let code: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @State private var copied = false

    var body: some View {
        let lines = code.components(separatedBy: "\n")
        NavigationStack {
            ScrollView([.horizontal, .vertical]) {
                HStack(alignment: .top, spacing: 12) {
                    Text((1...max(1, lines.count)).map(String.init).joined(separator: "\n"))
                        .font(.system(size: 13, design: .monospaced))
                        .lineSpacing(4)
                        .foregroundStyle(.tertiary)
                        .multilineTextAlignment(.trailing)
                        .fixedSize(horizontal: true, vertical: false)
                    Text(SyntaxHighlighter.highlight(code: code, language: language, colorScheme: colorScheme))
                        .font(.system(size: 13, design: .monospaced))
                        .lineSpacing(4)
                        .fixedSize(horizontal: true, vertical: false)
                        .textSelection(.enabled)
                }
                .padding(16)
            }
            .navigationTitle(language.isEmpty ? "代码预览" : language)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        UIPasteboard.general.string = code
                        copied = true
                    } label: {
                        Image(systemName: copied ? "checkmark" : "doc.on.doc")
                    }
                }
            }
        }
    }
}

// MARK: - Blockquote & GitHub Alerts (Desktop Palette)

private struct MarkdownBlockquoteView: View {
    private static let maxNestingDepth = 6

    let alert: MarkdownAlertKind?
    let lines: [String]
    let showCodeLineNumbers: Bool
    var isStreaming: Bool = false
    var compact: Bool = false
    var tone: MarkdownTextTone = .primary
    var depth: Int = 0
    let onOpenFile: ((FilePreviewTarget) -> Void)?
    let onOpenImage: ((String) -> Void)?

    @Environment(\.colorScheme) private var colorScheme

    private var accent: Color {
        let isDark = colorScheme == .dark
        guard let alert else {
            return isDark ? Color.white.opacity(0.20) : Color.black.opacity(0.16)
        }
        switch alert {
        case .note: return isDark ? Color(hex: 0x58A6FF) : Color(hex: 0x0969DA)
        case .tip: return isDark ? Color(hex: 0x3FB950) : Color(hex: 0x1A7F37)
        case .important: return isDark ? Color(hex: 0xA371F7) : Color(hex: 0x8250DF)
        case .warning: return isDark ? Color(hex: 0xD29922) : Color(hex: 0x9A6700)
        case .caution: return isDark ? Color(hex: 0xF85149) : Color(hex: 0xCF222E)
        }
    }

    var body: some View {
        HStack(alignment: .top, spacing: 11) {
            Capsule()
                .fill(accent)
                .frame(width: 3.5)

            VStack(alignment: .leading, spacing: 6) {
                if let alert {
                    Label(alert.localizedTitle, systemImage: alert.symbolName)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(accent)
                }

                if depth >= Self.maxNestingDepth {
                    Text(lines.joined(separator: "\n"))
                        .font(.system(size: 14))
                        .lineSpacing(4.5)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                } else {
                    MarkdownRenderView(
                        text: lines.joined(separator: "\n"),
                        showCodeLineNumbers: showCodeLineNumbers,
                        isStreaming: isStreaming,
                        compact: compact,
                        tone: tone,
                        blockquoteDepth: depth + 1,
                        onOpenFile: onOpenFile,
                        onOpenImage: onOpenImage
                    )
                }
            }
            .padding(.vertical, 2)
        }
        .padding(.horizontal, alert == nil ? 4 : 12)
        .padding(.vertical, alert == nil ? 2 : 9)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            if alert != nil {
                RoundedRectangle(cornerRadius: 11, style: .continuous)
                    .fill(accent.opacity(colorScheme == .dark ? 0.10 : 0.065))
            }
        }
    }
}

// MARK: - Rich GFM Table

private struct MarkdownTableView<CellContent: View>: View {
    let headers: [String]
    let alignments: [MarkdownColumnAlignment]
    let rows: [[String]]
    @ViewBuilder let inlineBuilder: (String, Bool) -> CellContent

    @Environment(\.colorScheme) private var colorScheme

    private func alignment(at col: Int) -> Alignment {
        guard col < alignments.count else { return .leading }
        switch alignments[col] {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    var body: some View {
        let isDark = colorScheme == .dark
        let borderColor = isDark ? Color.white.opacity(0.11) : Color.black.opacity(0.10)

        ScrollView(.horizontal, showsIndicators: true) {
            Grid(horizontalSpacing: 0, verticalSpacing: 0) {
                GridRow {
                    ForEach(headers.indices, id: \.self) { col in
                        inlineBuilder(headers[col], true)
                            .foregroundStyle(.primary)
                            .frame(minWidth: 88, maxWidth: 280, alignment: alignment(at: col))
                            .padding(.horizontal, 11)
                            .padding(.vertical, 8)
                    }
                }
                .background(isDark ? Color.white.opacity(0.07) : Color.black.opacity(0.045))

                ForEach(rows.indices, id: \.self) { rowIdx in
                    Divider().overlay(borderColor.opacity(0.6))
                    GridRow {
                        ForEach(headers.indices, id: \.self) { col in
                            let value = col < rows[rowIdx].count ? rows[rowIdx][col] : ""
                            inlineBuilder(value, false)
                                .foregroundStyle(.primary)
                                .frame(minWidth: 88, maxWidth: 280, alignment: alignment(at: col))
                                .padding(.horizontal, 11)
                                .padding(.vertical, 7.5)
                        }
                    }
                    .background(rowIdx.isMultiple(of: 2) ? Color.clear : (isDark ? Color.white.opacity(0.025) : Color.black.opacity(0.018)))
                }
            }
        }
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(isDark ? Color.white.opacity(0.02) : Color.black.opacity(0.01))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(borderColor, lineWidth: 0.75)
        )
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - Standalone Markdown Image

private struct MarkdownInlineImageBlock: View {
    let alt: String
    let urlString: String
    let onOpenImage: ((String) -> Void)?

    @Environment(AppState.self) private var appState
    @State private var localImage: UIImage?

    var body: some View {
        Group {
            if let localImage {
                Button {
                    onOpenImage?(urlString)
                } label: {
                    Image(uiImage: localImage)
                        .resizable()
                        .scaledToFit()
                        .frame(maxHeight: 260)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
            } else if let remoteURL = URL(string: urlString), remoteURL.scheme == "http" || remoteURL.scheme == "https" {
                AsyncImage(url: remoteURL) { phase in
                    switch phase {
                    case .success(let image):
                        Button {
                            onOpenImage?(urlString)
                        } label: {
                            image
                                .resizable()
                                .scaledToFit()
                                .frame(maxHeight: 260)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    case .failure:
                        Label(alt.isEmpty ? "图片加载失败" : alt, systemImage: "photo")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    default:
                        ProgressView()
                            .frame(height: 80)
                    }
                }
            } else {
                Label(alt.isEmpty ? (urlString as NSString).lastPathComponent : alt, systemImage: "photo")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .padding(10)
                    .background(Color.primary.opacity(0.05), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
        }
        .task(id: urlString) {
            localImage = nil
            if urlString.hasPrefix("/") || urlString.hasPrefix("file://") {
                if let data = await appState.fetchMediaData(uri: urlString), let img = UIImage(data: data) {
                    localImage = img
                }
            }
        }
    }
}
