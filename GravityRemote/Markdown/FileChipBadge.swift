import SwiftUI
import UIKit

// MARK: - File Preview Target & URL Codec

struct FilePreviewTarget: Identifiable, Hashable, Sendable {
    let uri: String
    let displayName: String
    let startLine: Int?
    let endLine: Int?

    var id: String { "\(uri)#\(startLine ?? 0)-\(endLine ?? 0)" }

    var lineSuffix: String? {
        guard let startLine, startLine > 0 else { return nil }
        if let endLine, endLine > startLine {
            return "#L\(startLine)-\(endLine)"
        }
        return "#L\(startLine)"
    }
}

enum FileReferenceCodec {
    static let customScheme = "agfile"

    static func parseFileURI(_ raw: String) -> (cleanUri: String, fileName: String, startLine: Int?, endLine: Int?) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        var startLine: Int?
        var endLine: Int?
        var pathPart = trimmed
        var fragment = ""

        if let comps = URLComponents(string: trimmed), comps.scheme == "file" {
            fragment = comps.fragment ?? ""
            pathPart = comps.path
        } else if trimmed.hasPrefix("file://") {
            let noScheme = String(trimmed.dropFirst("file://".count))
            if let hashIdx = noScheme.lastIndex(of: "#") {
                let tail = String(noScheme[noScheme.index(after: hashIdx)...])
                if tail.range(of: #"^[Ll]\d+(?:-[Ll]?\d+)?$"#, options: .regularExpression) != nil {
                    pathPart = String(noScheme[..<hashIdx])
                    fragment = tail
                } else {
                    pathPart = noScheme
                }
            } else {
                pathPart = noScheme
            }
            // 支持双重百分号解码（如 %2520 -> %20 -> 空格）
            let decoded1 = pathPart.removingPercentEncoding ?? pathPart
            pathPart = decoded1.removingPercentEncoding ?? decoded1
        } else if let hashIdx = trimmed.lastIndex(of: "#") {
            let tail = String(trimmed[trimmed.index(after: hashIdx)...])
            if tail.range(of: #"^[Ll]\d+(?:-[Ll]?\d+)?$"#, options: .regularExpression) != nil {
                pathPart = String(trimmed[..<hashIdx])
                fragment = tail
            }
        }

        if !fragment.isEmpty {
            let pattern = #"^[Ll](\d+)(?:-[Ll]?(\d+))?$"#
            if let regex = try? NSRegularExpression(pattern: pattern),
               let m = regex.firstMatch(in: fragment, range: NSRange(fragment.startIndex..., in: fragment)) {
                if let r1 = Range(m.range(at: 1), in: fragment) {
                    startLine = Int(fragment[r1])
                }
                if m.range(at: 2).location != NSNotFound, let r2 = Range(m.range(at: 2), in: fragment) {
                    endLine = Int(fragment[r2])
                } else {
                    endLine = startLine
                }
            }
        }

        let cleanUri = pathPart.hasPrefix("file://") ? pathPart : "file://\(pathPart)"
        let name = (pathPart as NSString).lastPathComponent
        return (cleanUri, name.isEmpty ? pathPart : name, startLine, endLine)
    }

    static func makeInterceptURL(uri: String, displayName: String, startLine: Int?, endLine: Int?) -> URL? {
        var comps = URLComponents()
        comps.scheme = customScheme
        comps.host = "open"
        var items = [
            URLQueryItem(name: "uri", value: uri),
            URLQueryItem(name: "name", value: displayName)
        ]
        if let startLine { items.append(URLQueryItem(name: "start", value: String(startLine))) }
        if let endLine { items.append(URLQueryItem(name: "end", value: String(endLine))) }
        comps.queryItems = items
        return comps.url
    }

    static func parseInterceptURL(_ url: URL) -> FilePreviewTarget? {
        guard url.scheme == customScheme,
              let comps = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let uri = comps.queryItems?.first(where: { $0.name == "uri" })?.value,
              !uri.isEmpty else {
            return nil
        }
        let name = comps.queryItems?.first(where: { $0.name == "name" })?.value ?? (uri as NSString).lastPathComponent
        let start = comps.queryItems?.first(where: { $0.name == "start" })?.value.flatMap(Int.init)
        let end = comps.queryItems?.first(where: { $0.name == "end" })?.value.flatMap(Int.init)
        return FilePreviewTarget(uri: uri, displayName: name, startLine: start, endLine: end)
    }

    static func isMediaFile(_ name: String) -> Bool {
        let ext = (name as NSString).pathExtension.lowercased()
        return ["png", "jpg", "jpeg", "gif", "webp", "heic", "mp4", "mov", "mp3", "wav", "m4a", "pdf"].contains(ext)
    }
}

// MARK: - Desktop Symbols File Type Spec

struct FileBadgeStyle: Sendable {
    let glyph: String
    let isSystemSymbol: Bool
    let tintHex: UInt32
    let darkTintHex: UInt32

    func color(isDark: Bool) -> Color {
        Color(hex: isDark ? darkTintHex : tintHex)
    }

    func uiColor(isDark: Bool) -> UIColor {
        UIColor(hex: isDark ? darkTintHex : tintHex)
    }

    static func resolve(fileName: String) -> FileBadgeStyle {
        let lower = fileName.lowercased()
        let ext = (lower as NSString).pathExtension

        if lower == "dockerfile" || lower.hasPrefix("dockerfile.") {
            return FileBadgeStyle(glyph: "shippingbox.fill", isSystemSymbol: true, tintHex: 0x2496ED, darkTintHex: 0x4FC3F7)
        }
        if lower == "package.json" || lower == "tsconfig.json" {
            return FileBadgeStyle(glyph: "{}", isSystemSymbol: false, tintHex: 0xC98A00, darkTintHex: 0xF2C94C)
        }

        switch ext {
        case "js", "mjs", "cjs", "jsx":
            return FileBadgeStyle(glyph: "JS", isSystemSymbol: false, tintHex: 0xC98A00, darkTintHex: 0xF2C94C)
        case "ts", "tsx":
            return FileBadgeStyle(glyph: "TS", isSystemSymbol: false, tintHex: 0x2F74C0, darkTintHex: 0x569CD6)
        case "md", "markdown", "mdx":
            return FileBadgeStyle(glyph: "M↓", isSystemSymbol: false, tintHex: 0x2F74C0, darkTintHex: 0x6AA9F2)
        case "json", "jsonc", "jsonl":
            return FileBadgeStyle(glyph: "{}", isSystemSymbol: false, tintHex: 0xC48A08, darkTintHex: 0xF2C94C)
        case "swift":
            return FileBadgeStyle(glyph: "swift", isSystemSymbol: true, tintHex: 0xE8572A, darkTintHex: 0xFF784E)
        case "py", "pyi":
            return FileBadgeStyle(glyph: "PY", isSystemSymbol: false, tintHex: 0x3572A5, darkTintHex: 0x5BA4E6)
        case "kt", "kts":
            return FileBadgeStyle(glyph: "KT", isSystemSymbol: false, tintHex: 0x7F52FF, darkTintHex: 0xA98BFF)
        case "html", "htm", "xml", "plist", "svg":
            return FileBadgeStyle(glyph: "<>", isSystemSymbol: false, tintHex: 0xD45526, darkTintHex: 0xF07A4F)
        case "css", "scss", "sass", "less":
            return FileBadgeStyle(glyph: "#", isSystemSymbol: false, tintHex: 0x2674C9, darkTintHex: 0x5BB3FF)
        case "sh", "zsh", "bash", "fish":
            return FileBadgeStyle(glyph: ">_", isSystemSymbol: false, tintHex: 0x4A5568, darkTintHex: 0xA0AEC0)
        case "yml", "yaml", "toml", "ini", "env":
            return FileBadgeStyle(glyph: "gearshape.fill", isSystemSymbol: true, tintHex: 0x6B7280, darkTintHex: 0x9CA3AF)
        case "sql", "db", "sqlite":
            return FileBadgeStyle(glyph: "cylinder.fill", isSystemSymbol: true, tintHex: 0x0D9488, darkTintHex: 0x2DD4BF)
        case "go":
            return FileBadgeStyle(glyph: "GO", isSystemSymbol: false, tintHex: 0x00ADD8, darkTintHex: 0x4DD9F5)
        case "rs":
            return FileBadgeStyle(glyph: "RS", isSystemSymbol: false, tintHex: 0xC45123, darkTintHex: 0xEC7D52)
        case "java":
            return FileBadgeStyle(glyph: "JV", isSystemSymbol: false, tintHex: 0xB07219, darkTintHex: 0xE29D3B)
        case "c", "h", "cpp", "cc", "hpp", "m", "mm":
            return FileBadgeStyle(glyph: "C", isSystemSymbol: false, tintHex: 0x4E6BC4, darkTintHex: 0x7E9BF2)
        case "png", "jpg", "jpeg", "gif", "webp", "heic":
            return FileBadgeStyle(glyph: "photo", isSystemSymbol: true, tintHex: 0x10B981, darkTintHex: 0x34D399)
        case "pdf":
            return FileBadgeStyle(glyph: "doc.richtext", isSystemSymbol: true, tintHex: 0xDC2626, darkTintHex: 0xF87171)
        case "log", "txt", "csv":
            return FileBadgeStyle(glyph: "doc.text", isSystemSymbol: true, tintHex: 0x71717A, darkTintHex: 0xA1A1AA)
        default:
            return FileBadgeStyle(glyph: "doc", isSystemSymbol: true, tintHex: 0x71717A, darkTintHex: 0xA1A1AA)
        }
    }
}

// MARK: - SwiftUI Micro Icon & Standalone File Chip

struct FileTypeMicroIcon: View {
    let fileName: String
    var size: CGFloat = 15

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let style = FileBadgeStyle.resolve(fileName: fileName)
        let isDark = colorScheme == .dark
        Group {
            if style.isSystemSymbol {
                Image(systemName: style.glyph)
                    .font(.system(size: size * 0.80, weight: .medium))
                    .foregroundStyle(style.color(isDark: isDark))
            } else {
                Text(style.glyph)
                    .font(.system(size: size * 0.60, weight: .bold, design: .rounded))
                    .foregroundStyle(style.color(isDark: isDark))
                    .minimumScaleFactor(0.75)
                    .lineLimit(1)
            }
        }
        .frame(width: size, height: size, alignment: .center)
    }
}

struct FileChipBadge: View {
    let fileName: String
    var lineSuffix: String? = nil
    var compact: Bool = false
    var onTap: (() -> Void)? = nil

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let isDark = colorScheme == .dark
        let bg = isDark ? Color.white.opacity(0.065) : Color(red: 15/255, green: 23/255, blue: 42/255).opacity(0.045)
        let border = isDark ? Color.white.opacity(0.11) : Color(red: 15/255, green: 23/255, blue: 42/255).opacity(0.10)

        let content = HStack(spacing: 4) {
            FileTypeMicroIcon(fileName: fileName, size: compact ? 13.5 : 15)
            Text(fileName)
                .font(.system(size: compact ? 12.5 : 13, weight: .medium))
                .foregroundStyle(.primary)
                .lineLimit(1)
                .truncationMode(.middle)
            if let lineSuffix, !lineSuffix.isEmpty {
                Text(lineSuffix)
                    .font(.system(size: compact ? 11.5 : 12, weight: .regular, design: .monospaced))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
        .padding(.horizontal, compact ? 5.5 : 6.5)
        .padding(.vertical, compact ? 2 : 3)
        .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(bg))
        .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).strokeBorder(border, lineWidth: 0.7))

        if let onTap {
            Button(action: onTap) {
                content
            }
            .buttonStyle(.plain)
        } else {
            content
        }
    }
}

// MARK: - Inline Text Micro Icon Cache (for Native Text Flow)

final class FileInlineIconRenderer: @unchecked Sendable {
    static let shared = FileInlineIconRenderer()
    private let cache = NSCache<NSString, UIImage>()

    private init() {
        cache.countLimit = 120
    }

    func image(for fileName: String, isDark: Bool, scale: CGFloat) -> UIImage {
        let style = FileBadgeStyle.resolve(fileName: fileName)
        let key = "\(style.glyph)|\(style.isSystemSymbol)|\(isDark)|\(Int(scale))" as NSString
        if let cached = cache.object(forKey: key) {
            return cached
        }

        let size = CGSize(width: 15, height: 14)
        let format = UIGraphicsImageRendererFormat()
        format.scale = max(2, scale)
        format.opaque = false

        let renderer = UIGraphicsImageRenderer(size: size, format: format)
        let img = renderer.image { _ in
            let tint = style.uiColor(isDark: isDark)
            if style.isSystemSymbol {
                let cfg = UIImage.SymbolConfiguration(pointSize: 10.5, weight: .medium)
                if let sym = UIImage(systemName: style.glyph, withConfiguration: cfg)?.withTintColor(tint, renderingMode: .alwaysOriginal) {
                    let s = sym.size
                    let rect = CGRect(
                        x: (size.width - s.width) / 2,
                        y: (size.height - s.height) / 2,
                        width: s.width,
                        height: s.height
                    )
                    sym.draw(in: rect)
                }
            } else {
                let fontSize: CGFloat = style.glyph.count >= 2 ? 8.6 : 10.0
                let attrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.systemFont(ofSize: fontSize, weight: .bold),
                    .foregroundColor: tint
                ]
                let ns = style.glyph as NSString
                let textSize = ns.size(withAttributes: attrs)
                let rect = CGRect(
                    x: (size.width - textSize.width) / 2,
                    y: (size.height - textSize.height) / 2 + 0.3,
                    width: textSize.width,
                    height: textSize.height
                )
                ns.draw(in: rect, withAttributes: attrs)
            }
        }
        cache.setObject(img, forKey: key)
        return img
    }
}

// MARK: - iOS Native TextRenderer for Rounded Inline Code & File Chips

struct InlinePillAttribute: TextAttribute, Hashable {
    enum Style: Hashable, Sendable {
        case code
        case fileChip
    }
    let style: Style
    let groupId: Int
}

struct AntigravityInlineTextRenderer: TextRenderer {
    let isDark: Bool

    func draw(layout: Text.Layout, in ctx: inout GraphicsContext) {
        let codeFill = isDark
            ? Color.white.opacity(0.085)
            : Color(red: 10/255, green: 10/255, blue: 12/255).opacity(0.05)
        let chipFill = isDark
            ? Color.white.opacity(0.068)
            : Color(red: 15/255, green: 23/255, blue: 42/255).opacity(0.045)
        let chipStroke = isDark
            ? Color.white.opacity(0.12)
            : Color(red: 15/255, green: 23/255, blue: 42/255).opacity(0.105)

        for line in layout {
            // 1. 先按同一行内连续的相同 InlinePillAttribute 合并绘制圆角底框，再画文字
            var activeAttr: InlinePillAttribute?
            var mergedRect: CGRect?

            func flushPill() {
                guard let attr = activeAttr, let rect = mergedRect else { return }
                let padX: CGFloat = attr.style == .fileChip ? 3.2 : 2.4
                let padY: CGFloat = attr.style == .fileChip ? 1.2 : 0.7
                let box = rect.insetBy(dx: -padX, dy: -padY)
                let radius: CGFloat = attr.style == .fileChip ? 5.5 : 4.2
                let path = Path(roundedRect: box, cornerRadius: radius)
                switch attr.style {
                case .code:
                    ctx.fill(path, with: .color(codeFill))
                case .fileChip:
                    ctx.fill(path, with: .color(chipFill))
                    ctx.stroke(path, with: .color(chipStroke), lineWidth: 0.7)
                }
                activeAttr = nil
                mergedRect = nil
            }

            for run in line {
                let attr = run[InlinePillAttribute.self]
                if attr != activeAttr {
                    flushPill()
                    activeAttr = attr
                }
                if attr != nil {
                    let r = run.typographicBounds.rect
                    if let cur = mergedRect {
                        mergedRect = cur.union(r)
                    } else {
                        mergedRect = r
                    }
                }
            }
            flushPill()

            // 2. 绘制该行原始文本与嵌入微标
            ctx.draw(line)
        }
    }
}

// MARK: - Color Hex Helpers

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

extension UIColor {
    convenience init(hex: UInt32, alpha: CGFloat = 1.0) {
        let r = CGFloat((hex >> 16) & 0xFF) / 255.0
        let g = CGFloat((hex >> 8) & 0xFF) / 255.0
        let b = CGFloat(hex & 0xFF) / 255.0
        self.init(red: r, green: g, blue: b, alpha: alpha)
    }
}
