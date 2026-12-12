import Foundation
import SwiftUI

/// 专为 Apple Watch 低算力小屏打造的轻量级 Markdown 块级渲染引擎：
/// - 杜绝深度递归 Text 拼接与流式正则词法卡顿
/// - 代码块默认展示高对比紧凑预览，支持点击全屏阅读
/// - 保留 GitHub Alerts、三态任务列表、内联 file:// 文件链接点击直达代码快览
struct WatchLiteMarkdownView: View {
    let text: String
    var compact: Bool = false
    var maxInlineCodeLines: Int = 6
    var onOpenFile: ((String, Int?, Int?) -> Void)? = nil
    var onExpandCode: ((String, String) -> Void)? = nil

    private var blocks: [WatchMarkdownBlock] {
        WatchMarkdownBlockCache.shared.parse(text)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: compact ? 5 : 7) {
            ForEach(blocks) { block in
                blockView(block)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private func blockView(_ block: WatchMarkdownBlock) -> some View {
        switch block.kind {
        case .heading(let level, let content):
            inlineText(content)
                .font(.system(size: headingSize(level), weight: level <= 2 ? .bold : .semibold))
                .foregroundStyle(.primary)
                .padding(.top, level <= 2 ? 3 : 1)

        case .paragraph(let content):
            inlineText(content)
                .font(.system(size: compact ? 12.5 : 13.5))
                .foregroundStyle(compact ? .secondary : .primary)
                .lineSpacing(2)

        case .codeBlock(let language, let code):
            WatchCompactCodeCard(
                language: language,
                code: code,
                maxPreviewLines: maxInlineCodeLines,
                onExpand: onExpandCode
            )

        case .quote(let alertKind, let content):
            let accent = alertKind?.color ?? WatchTheme.brandBlue
            VStack(alignment: .leading, spacing: 3) {
                if let alertKind {
                    Label(alertKind.label, systemImage: alertKind.symbol)
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(accent)
                }
                inlineText(content)
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
                    .lineSpacing(1.5)
            }
            .padding(.leading, 8)
            .padding(.vertical, 5)
            .padding(.trailing, 6)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .fill(accent.opacity(0.10))
            )
            .overlay(alignment: .leading) {
                RoundedRectangle(cornerRadius: 2)
                    .fill(accent)
                    .frame(width: 2.5)
                    .padding(.vertical, 3)
            }

        case .listItem(let marker, let content):
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                listMarkerView(marker)
                inlineText(content)
                    .font(.system(size: compact ? 12 : 13))
                    .foregroundStyle(compact ? .secondary : .primary)
                    .lineSpacing(1.5)
            }

        case .divider:
            Rectangle()
                .fill(Color.white.opacity(0.14))
                .frame(height: 0.7)
                .padding(.vertical, 2)
        }
    }

    @ViewBuilder
    private func listMarkerView(_ marker: WatchListMarker) -> some View {
        switch marker {
        case .bullet:
            Text("•")
                .font(.system(size: 12, weight: .bold))
                .foregroundStyle(WatchTheme.brandCyan)
        case .ordered(let index):
            Text("\(index).")
                .font(.system(size: 11, weight: .semibold, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(WatchTheme.brandCyan)
        case .taskDone:
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 11))
                .foregroundStyle(WatchTheme.onlineGreen)
        case .taskInProgress:
            Image(systemName: "smallcircle.filled.circle")
                .font(.system(size: 11))
                .foregroundStyle(WatchTheme.brandBlue)
        case .taskTodo:
            Image(systemName: "circle")
                .font(.system(size: 11))
                .foregroundStyle(.secondary)
        }
    }

    private func headingSize(_ level: Int) -> CGFloat {
        switch level {
        case 1: return 15.5
        case 2: return 14.5
        default: return 13.5
        }
    }

    @ViewBuilder
    private func inlineText(_ raw: String) -> some View {
        let parsed = WatchInlineMarkdownHelper.render(raw)
        if parsed.fileTargets.isEmpty {
            Text(parsed.attributed)
                .fixedSize(horizontal: false, vertical: true)
        } else {
            VStack(alignment: .leading, spacing: 4) {
                Text(parsed.attributed)
                    .fixedSize(horizontal: false, vertical: true)
                if let onOpenFile {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 5) {
                            ForEach(parsed.fileTargets) { target in
                                Button {
                                    WatchHaptics.tap()
                                    onOpenFile(target.uri, target.startLine, target.endLine)
                                } label: {
                                    HStack(spacing: 3) {
                                        Image(systemName: "doc.text")
                                            .font(.system(size: 9.5, weight: .semibold))
                                            .foregroundStyle(WatchTheme.brandCyan)
                                        Text(target.displayLabel)
                                            .font(.system(size: 10.5, weight: .medium, design: .monospaced))
                                            .lineLimit(1)
                                    }
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 3)
                                    .background(Color.white.opacity(0.09), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 6, style: .continuous)
                                            .strokeBorder(Color.white.opacity(0.14), lineWidth: 0.5)
                                    )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
            }
        }
    }
}

/// 紧凑代码块卡片：仅展示前 N 行预览，轻点全屏查看完整代码，绝不撑垮手表滚动性能
private struct WatchCompactCodeCard: View {
    let language: String
    let code: String
    let maxPreviewLines: Int
    let onExpand: ((String, String) -> Void)?

    private var previewInfo: (text: String, totalLines: Int, truncated: Bool) {
        let lines = code.split(separator: "\n", omittingEmptySubsequences: false)
        let total = lines.count
        if total <= maxPreviewLines {
            return (code, total, false)
        }
        let head = lines.prefix(maxPreviewLines).joined(separator: "\n")
        return (head, total, true)
    }

    var body: some View {
        let info = previewInfo
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 5) {
                Text(language.isEmpty ? "CODE" : language.uppercased())
                    .font(.system(size: 9.5, weight: .bold, design: .monospaced))
                    .foregroundStyle(WatchTheme.brandCyan)
                Spacer()
                Text("\(info.totalLines) 行")
                    .font(.system(size: 9.5, design: .rounded))
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
                if onExpand != nil {
                    Image(systemName: "arrow.up.left.and.arrow.down.right")
                        .font(.system(size: 9, weight: .semibold))
                        .foregroundStyle(.secondary)
                }
            }
            .padding(.horizontal, 7)
            .padding(.top, 5)

            Text(info.text)
                .font(.system(size: 10.5, design: .monospaced))
                .foregroundStyle(Color(white: 0.90))
                .lineSpacing(1.5)
                .lineLimit(maxPreviewLines)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 7)
                .padding(.bottom, info.truncated ? 2 : 6)

            if info.truncated {
                Text("点击展开全部 \(info.totalLines) 行…")
                    .font(.system(size: 10, weight: .medium))
                    .foregroundStyle(WatchTheme.brandBlue)
                    .padding(.horizontal, 7)
                    .padding(.bottom, 5)
            }
        }
        .background(WatchTheme.codeBlockSurface, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .strokeBorder(Color.white.opacity(0.11), lineWidth: 0.6)
        )
        .contentShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        .onTapGesture {
            if let onExpand {
                WatchHaptics.tap()
                onExpand(language, code)
            }
        }
    }
}

// MARK: - 轻量块级解析器 + 受控小容量缓存（严格限 48 条防手表内存膨胀）

enum WatchListMarker: Sendable {
    case bullet
    case ordered(Int)
    case taskDone
    case taskInProgress
    case taskTodo
}

enum WatchAlertKind: String, Sendable {
    case note = "NOTE"
    case tip = "TIP"
    case important = "IMPORTANT"
    case warning = "WARNING"
    case caution = "CAUTION"

    var label: String {
        switch self {
        case .note: return "说明"
        case .tip: return "提示"
        case .important: return "重要"
        case .warning: return "注意"
        case .caution: return "警告"
        }
    }

    var symbol: String {
        switch self {
        case .note: return "info.circle.fill"
        case .tip: return "lightbulb.fill"
        case .important: return "exclamationmark.bubble.fill"
        case .warning: return "exclamationmark.triangle.fill"
        case .caution: return "octagon.fill"
        }
    }

    var color: Color {
        switch self {
        case .note: return WatchTheme.brandBlue
        case .tip: return WatchTheme.onlineGreen
        case .important: return WatchTheme.energyViolet
        case .warning: return WatchTheme.warningAmber
        case .caution: return WatchTheme.dangerRed
        }
    }
}

struct WatchMarkdownBlock: Identifiable, Sendable {
    enum Kind: Sendable {
        case heading(Int, String)
        case paragraph(String)
        case codeBlock(String, String)
        case quote(WatchAlertKind?, String)
        case listItem(WatchListMarker, String)
        case divider
    }

    let id: Int
    let kind: Kind
}

private final class WatchMarkdownBox: NSObject {
    let blocks: [WatchMarkdownBlock]
    init(_ blocks: [WatchMarkdownBlock]) { self.blocks = blocks }
}

private final class WatchMarkdownBlockCache: @unchecked Sendable {
    static let shared = WatchMarkdownBlockCache()
    private let cache: NSCache<NSString, WatchMarkdownBox> = {
        let c = NSCache<NSString, WatchMarkdownBox>()
        c.countLimit = 48
        return c
    }()

    func parse(_ raw: String) -> [WatchMarkdownBlock] {
        // 手表端限制单条最大解析长度（12000 字符），超出安全截断保帧率
        let source = raw.count > 12_000 ? String(raw.prefix(12_000)) + "\n\n…" : raw
        let key = NSString(string: "\(source.count):\(source.prefix(48)):\(source.suffix(48))")
        if let hit = cache.object(forKey: key) {
            return hit.blocks
        }
        let parsed = Self.parseBlocks(source)
        cache.setObject(WatchMarkdownBox(parsed), forKey: key)
        return parsed
    }

    private static func parseBlocks(_ text: String) -> [WatchMarkdownBlock] {
        let normalized = text.replacingOccurrences(of: "\r\n", with: "\n")
        let lines = normalized.split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
        var blocks: [WatchMarkdownBlock] = []
        var nextId = 0
        var i = 0
        var paragraphBuffer: [String] = []

        func flushParagraph() {
            guard !paragraphBuffer.isEmpty else { return }
            let joined = paragraphBuffer.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
            paragraphBuffer.removeAll(keepingCapacity: true)
            if !joined.isEmpty {
                blocks.append(WatchMarkdownBlock(id: nextId, kind: .paragraph(joined)))
                nextId += 1
            }
        }

        while i < lines.count {
            let line = lines[i]
            let trimmed = line.trimmingCharacters(in: .whitespaces)

            // 1. 围栏代码块
            if trimmed.hasPrefix("```") {
                flushParagraph()
                let lang = String(trimmed.dropFirst(3)).trimmingCharacters(in: .whitespaces)
                var codeLines: [String] = []
                i += 1
                while i < lines.count {
                    let cur = lines[i]
                    if cur.trimmingCharacters(in: .whitespaces).hasPrefix("```") {
                        i += 1
                        break
                    }
                    codeLines.append(cur)
                    i += 1
                }
                blocks.append(WatchMarkdownBlock(id: nextId, kind: .codeBlock(lang, codeLines.joined(separator: "\n"))))
                nextId += 1
                continue
            }

            // 2. 空行
            if trimmed.isEmpty {
                flushParagraph()
                i += 1
                continue
            }

            // 3. 分割线
            if trimmed == "---" || trimmed == "***" || trimmed == "___" {
                flushParagraph()
                blocks.append(WatchMarkdownBlock(id: nextId, kind: .divider))
                nextId += 1
                i += 1
                continue
            }

            // 4. 标题
            if trimmed.hasPrefix("#") {
                let hashes = trimmed.prefix { $0 == "#" }
                if hashes.count >= 1 && hashes.count <= 6 {
                    let rest = trimmed.dropFirst(hashes.count)
                    if rest.first == " " {
                        flushParagraph()
                        blocks.append(WatchMarkdownBlock(id: nextId, kind: .heading(hashes.count, String(rest.dropFirst()).trimmingCharacters(in: .whitespaces))))
                        nextId += 1
                        i += 1
                        continue
                    }
                }
            }

            // 5. 引用块 / GFM Alert
            if trimmed.hasPrefix(">") {
                flushParagraph()
                var quoteLines: [String] = []
                var alertKind: WatchAlertKind?
                while i < lines.count {
                    let qt = lines[i].trimmingCharacters(in: .whitespaces)
                    guard qt.hasPrefix(">") else { break }
                    var inner = String(qt.dropFirst())
                    if inner.hasPrefix(" ") { inner.removeFirst() }
                    if quoteLines.isEmpty && alertKind == nil,
                       inner.hasPrefix("[!") && inner.hasSuffix("]") {
                        let tag = String(inner.dropFirst(2).dropLast()).uppercased()
                        if let matched = WatchAlertKind(rawValue: tag) {
                            alertKind = matched
                            i += 1
                            continue
                        }
                    }
                    quoteLines.append(inner)
                    i += 1
                }
                let qText = quoteLines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                if !qText.isEmpty || alertKind != nil {
                    blocks.append(WatchMarkdownBlock(id: nextId, kind: .quote(alertKind, qText)))
                    nextId += 1
                }
                continue
            }

            // 6. 列表与任务列表
            if let (marker, content) = parseListLine(trimmed) {
                flushParagraph()
                blocks.append(WatchMarkdownBlock(id: nextId, kind: .listItem(marker, content)))
                nextId += 1
                i += 1
                continue
            }

            // 7. 普通段落累积
            paragraphBuffer.append(line)
            i += 1
        }
        flushParagraph()
        return blocks
    }

    private static func parseListLine(_ trimmed: String) -> (WatchListMarker, String)? {
        if trimmed.hasPrefix("- [x] ") || trimmed.hasPrefix("- [X] ") {
            return (.taskDone, String(trimmed.dropFirst(6)))
        }
        if trimmed.hasPrefix("- [/] ") {
            return (.taskInProgress, String(trimmed.dropFirst(6)))
        }
        if trimmed.hasPrefix("- [ ] ") {
            return (.taskTodo, String(trimmed.dropFirst(6)))
        }
        if trimmed.hasPrefix("- ") || trimmed.hasPrefix("* ") || trimmed.hasPrefix("• ") {
            return (.bullet, String(trimmed.dropFirst(2)))
        }
        if let dotIdx = trimmed.firstIndex(of: "."), dotIdx > trimmed.startIndex {
            let prefix = trimmed[..<dotIdx]
            if let num = Int(prefix) {
                let after = trimmed.index(after: dotIdx)
                if after < trimmed.endIndex, trimmed[after] == " " {
                    return (.ordered(num), String(trimmed[trimmed.index(after: after)...]))
                }
            }
        }
        return nil
    }
}

// MARK: - 内联 Markdown 与 file:// 文件引用轻量提取

struct WatchInlineFileTarget: Identifiable, Hashable, Sendable {
    let id: String
    let displayLabel: String
    let uri: String
    let startLine: Int?
    let endLine: Int?
}

private enum WatchInlineMarkdownHelper {
    private static let fileLinkRegex = try? NSRegularExpression(
        pattern: #"\[([^\]]+)\]\((file://[^)\s]+)\)"#,
        options: []
    )

    static func render(_ raw: String) -> (attributed: AttributedString, fileTargets: [WatchInlineFileTarget]) {
        var targets: [WatchInlineFileTarget] = []
        var seen: Set<String> = []
        var cleaned = raw

        if let regex = fileLinkRegex {
            let ns = raw as NSString
            let matches = regex.matches(in: raw, range: NSRange(location: 0, length: ns.length))
            if !matches.isEmpty {
                var rebuilt = raw
                for match in matches.reversed() {
                    guard match.numberOfRanges >= 3 else { continue }
                    let label = ns.substring(with: match.range(at: 1))
                    let urlStr = ns.substring(with: match.range(at: 2))
                    let (cleanURI, sLine, eLine) = splitLineFragment(urlStr)
                    if seen.insert("\(cleanURI)#\(sLine ?? 0)").inserted, targets.count < 4 {
                        let baseName = URL(string: cleanURI)?.lastPathComponent ?? label
                        let shortLabel: String
                        if let sLine {
                            shortLabel = "\(baseName):L\(sLine)"
                        } else {
                            shortLabel = baseName
                        }
                        targets.insert(
                            WatchInlineFileTarget(
                                id: "\(cleanURI)#\(sLine ?? 0)-\(eLine ?? 0)",
                                displayLabel: shortLabel,
                                uri: cleanURI,
                                startLine: sLine,
                                endLine: eLine
                            ),
                            at: 0
                        )
                    }
                    if let swiftRange = Range(match.range, in: rebuilt) {
                        rebuilt.replaceSubrange(swiftRange, with: "`\(label)`")
                    }
                }
                cleaned = rebuilt
            }
        }

        let options = AttributedString.MarkdownParsingOptions(
            interpretedSyntax: .inlineOnlyPreservingWhitespace
        )
        let attr = (try? AttributedString(markdown: cleaned, options: options)) ?? AttributedString(cleaned)
        return (attr, targets)
    }

    private static func splitLineFragment(_ urlStr: String) -> (String, Int?, Int?) {
        guard let hashIdx = urlStr.firstIndex(of: "#") else {
            return (urlStr, nil, nil)
        }
        let base = String(urlStr[..<hashIdx])
        let frag = String(urlStr[urlStr.index(after: hashIdx)...]).uppercased()
        let parts = frag.split(separator: "-")
        func parseLine(_ s: Substring) -> Int? {
            let trimmed = s.hasPrefix("L") ? s.dropFirst() : s
            return Int(trimmed)
        }
        let start = parts.first.flatMap(parseLine)
        let end = parts.count > 1 ? parseLine(parts[1]) : start
        return (base, start, end)
    }
}
