import SwiftUI
import UIKit

// MARK: - 1. Native File Code / Markdown Preview Sheet

struct FilePreviewSheet: View {
    let target: FilePreviewTarget

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    @State private var preview: FilePreviewResponse?
    @State private var highlightedLines: [AttributedString] = []
    @State private var isHighlighting = false
    @State private var isLoading = true
    @State private var errorText: String?
    @State private var softWrap = false
    @State private var renderMarkdown = false
    @State private var copiedCode = false
    @State private var didAutoScroll = false
    @State private var scrollToTargetTrigger = 0
    @State private var copyResetTask: Task<Void, Never>?
    @State private var autoScrollTask: Task<Void, Never>?

    private var highlightTaskKey: String {
        guard let preview, !preview.isBinary, !(isMarkdownFile && renderMarkdown) else {
            return "none"
        }
        return "\(preview.id)|\(preview.language)|\(preview.content.utf8.count)|\(colorScheme == .dark ? "d" : "l")"
    }

    private var isMarkdownFile: Bool {
        let lang = (preview?.language ?? "").lowercased()
        let ext = (target.displayName as NSString).pathExtension.lowercased()
        return lang == "markdown" || ext == "md" || ext == "markdown"
    }

    var body: some View {
        NavigationStack {
            Group {
                if isLoading {
                    VStack(spacing: 12) {
                        ProgressView()
                        Text("正在读取电脑端文件…")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if let errorText {
                    ContentUnavailableView(
                        "无法预览文件",
                        systemImage: "doc.questionmark",
                        description: Text(errorText)
                    )
                } else if let preview {
                    if preview.isBinary {
                        ContentUnavailableView(
                            preview.fileName,
                            systemImage: "doc.zipper",
                            description: Text("二进制文件（\(ByteCountFormatter.string(fromByteCount: Int64(preview.sizeBytes), countStyle: .file))），暂不支持文本预览")
                        )
                    } else {
                        VStack(spacing: 0) {
                            fileMetaBar(preview)
                            Divider().opacity(0.5)

                            if isMarkdownFile && renderMarkdown {
                                ScrollView {
                                    MarkdownRenderView(text: preview.content, showCodeLineNumbers: true)
                                        .padding(16)
                                }
                                .scrollEdgeEffectStyle(.soft, for: .all)
                            } else {
                                highlightedCodeReader(preview)
                            }
                        }
                    }
                }
            }
            .navigationTitle(preview?.fileName ?? target.displayName)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    if isMarkdownFile, preview != nil {
                        Button {
                            withAnimation(.snappy(duration: 0.2)) {
                                renderMarkdown.toggle()
                            }
                        } label: {
                            Image(systemName: renderMarkdown ? "chevron.left.forwardslash.chevron.right" : "doc.richtext")
                        }
                        .accessibilityLabel(renderMarkdown ? "查看源码" : "Markdown 预览")
                    }

                    if !renderMarkdown, preview != nil {
                        Button {
                            softWrap.toggle()
                        } label: {
                            Image(systemName: softWrap ? "arrow.turn.down.left" : "arrow.left.and.right")
                                .foregroundStyle(softWrap ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .primary)
                        }
                        .accessibilityLabel(softWrap ? "关闭自动换行" : "开启自动换行")
                    }

                    if let preview {
                        Menu {
                            Button {
                                UIPasteboard.general.string = preview.content
                                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                copiedCode = true
                                copyResetTask?.cancel()
                                copyResetTask = Task {
                                    try? await Task.sleep(for: .seconds(1.5))
                                    guard !Task.isCancelled else { return }
                                    copiedCode = false
                                }
                            } label: {
                                Label(copiedCode ? "已复制全文" : "复制文件内容", systemImage: copiedCode ? "checkmark" : "doc.on.doc")
                            }
                            Button {
                                UIPasteboard.general.string = preview.path
                                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                            } label: {
                                Label("复制本地路径", systemImage: "link")
                            }
                        } label: {
                            Image(systemName: copiedCode ? "checkmark.circle.fill" : "ellipsis.circle")
                                .foregroundStyle(copiedCode ? LiquidGlassTheme.successText(for: colorScheme) : .primary)
                        }
                        .accessibilityLabel(copiedCode ? "已复制文件内容" : "复制与更多操作")
                    }
                }
            }
        }
        .task(id: target.id) {
            isLoading = true
            errorText = nil
            didAutoScroll = false
            highlightedLines = []
            do {
                let res = try await appState.fetchFilePreview(
                    uri: target.uri,
                    startLine: target.startLine,
                    endLine: target.endLine
                )
                preview = res
                let ext = (res.fileName as NSString).pathExtension.lowercased()
                let isMd = res.language.lowercased() == "markdown" || ext == "md" || ext == "markdown"
                // 若未指定精确行号且为 Markdown 文档，默认以美观排版预览打开
                renderMarkdown = isMd && (target.startLine == nil)
            } catch {
                errorText = error.localizedDescription
            }
            isLoading = false
        }
        .task(id: highlightTaskKey) {
            guard let preview, !preview.isBinary, !(isMarkdownFile && renderMarkdown) else {
                highlightedLines = []
                isHighlighting = false
                return
            }
            isHighlighting = true
            let content = preview.content
            let lang = preview.language
            let scheme = colorScheme
            let computed = await Task.detached(priority: .userInitiated) {
                let rawLines = content.components(separatedBy: "\n")
                return SyntaxHighlighter.highlightLines(rawLines, language: lang, colorScheme: scheme)
            }.value
            guard !Task.isCancelled else { return }
            highlightedLines = computed
            isHighlighting = false
        }
        .onDisappear {
            copyResetTask?.cancel()
            copyResetTask = nil
            autoScrollTask?.cancel()
            autoScrollTask = nil
        }
    }

    private func fileMetaBar(_ preview: FilePreviewResponse) -> some View {
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        return HStack(spacing: 8) {
            FileTypeMicroIcon(fileName: preview.fileName, size: 14)
            Text(preview.relativePath)
                .font(.system(size: 12, design: .monospaced))
                .foregroundStyle(.secondary)
                .lineLimit(1)
                .truncationMode(.head)

            Spacer(minLength: 6)

            if let s = preview.startLine ?? target.startLine {
                let e = preview.endLine ?? target.endLine ?? s
                let lineLabel = e > s ? "L\(s)-\(e)" : "L\(s)"
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    if isMarkdownFile && renderMarkdown {
                        didAutoScroll = false
                        withAnimation(.snappy(duration: 0.2)) {
                            renderMarkdown = false
                        }
                    } else {
                        scrollToTargetTrigger += 1
                    }
                } label: {
                    Text(lineLabel)
                        .font(.system(size: 11, weight: .semibold, design: .monospaced))
                        .foregroundStyle(accent)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2.5)
                        .background(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme), in: Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("滚动到目标高亮行 \(lineLabel)")
            }

            Text("\(preview.totalLines) 行")
                .font(.system(size: 11, design: .monospaced))
                .foregroundStyle(.tertiary)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme))
    }

    private func isLineSelected(_ lineNum: Int, start: Int?, end: Int?) -> Bool {
        guard let start, let end else { return false }
        return lineNum >= start && lineNum <= end
    }

    @ViewBuilder
    private func highlightedCodeReader(_ preview: FilePreviewResponse) -> some View {
        let hlStart = preview.startLine ?? target.startLine
        let hlEnd = preview.endLine ?? target.endLine ?? hlStart
        let gutterWidth = max(34, CGFloat(String(max(1, highlightedLines.count)).count) * 8.5 + 14)
        let gutterColumnWidth = gutterWidth + 14
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let highlightBg = LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme)

        if isHighlighting && highlightedLines.isEmpty {
            VStack(spacing: 10) {
                ProgressView()
                Text("正在解析代码高亮…")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            GeometryReader { geo in
                ScrollViewReader { proxy in
                    ScrollView(.vertical) {
                        VStack(alignment: .leading, spacing: 0) {
                            if softWrap {
                                wrappedCodeList(
                                    hlStart: hlStart,
                                    hlEnd: hlEnd,
                                    gutterWidth: gutterWidth,
                                    gutterColumnWidth: gutterColumnWidth,
                                    accent: accent,
                                    highlightBg: highlightBg
                                )
                            } else {
                                fixedGutterCodeView(
                                    viewportWidth: geo.size.width,
                                    hlStart: hlStart,
                                    hlEnd: hlEnd,
                                    gutterWidth: gutterWidth,
                                    gutterColumnWidth: gutterColumnWidth,
                                    accent: accent,
                                    highlightBg: highlightBg
                                )
                            }

                            if preview.truncated {
                                Text("文件较大，当前已展示前 260 KB 内容")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .padding(14)
                            }
                        }
                        .padding(.vertical, 8)
                    }
                    .onChange(of: highlightedLines.count, initial: true) { _, count in
                        if !didAutoScroll, count > 0, let s = hlStart, s > 1 {
                            didAutoScroll = true
                            autoScrollTask?.cancel()
                            autoScrollTask = Task {
                                try? await Task.sleep(for: .milliseconds(80))
                                guard !Task.isCancelled else { return }
                                withAnimation(.easeOut(duration: 0.25)) {
                                    proxy.scrollTo(s, anchor: .center)
                                }
                            }
                        }
                    }
                    .onChange(of: scrollToTargetTrigger) { _, _ in
                        guard let s = hlStart, !highlightedLines.isEmpty else { return }
                        withAnimation(.easeOut(duration: 0.28)) {
                            proxy.scrollTo(s, anchor: .center)
                        }
                    }
                }
            }
        }
    }

    private func fixedGutterCodeView(
        viewportWidth: CGFloat,
        hlStart: Int?,
        hlEnd: Int?,
        gutterWidth: CGFloat,
        gutterColumnWidth: CGFloat,
        accent: Color,
        highlightBg: Color
    ) -> some View {
        let fixedRowHeight: CGFloat = 20
        let minCodeWidth = max(0, viewportWidth - gutterColumnWidth)
        let gutterMuted = LiquidGlassTheme.neutralMetaAccent(for: colorScheme).opacity(0.75)

        return HStack(alignment: .top, spacing: 0) {
            // 左侧固定行号列（仅在 softWrap == false 时使用，每行固定 20pt 高度与右侧严格对齐）
            LazyVStack(alignment: .trailing, spacing: 0) {
                ForEach(Array(highlightedLines.enumerated()), id: \.offset) { idx, _ in
                    let lineNum = idx + 1
                    let isSelected = isLineSelected(lineNum, start: hlStart, end: hlEnd)

                    Text("\(lineNum)")
                        .font(.system(size: 12.5, design: .monospaced))
                        .foregroundStyle(isSelected ? accent : gutterMuted)
                        .lineLimit(1)
                        .frame(width: gutterWidth, height: fixedRowHeight, alignment: .trailing)
                        .padding(.leading, 8)
                        .padding(.trailing, 6)
                        .background(isSelected ? highlightBg : Color.clear)
                        .overlay(alignment: .leading) {
                            if isSelected {
                                Rectangle()
                                    .fill(accent)
                                    .frame(width: 2.5)
                            }
                        }
                        .id(lineNum)
                }
            }
            .frame(width: gutterColumnWidth)
            .overlay(alignment: .trailing) {
                Rectangle()
                    .fill(LiquidGlassTheme.cardBorder(for: colorScheme))
                    .frame(width: 0.5)
            }

            // 右侧独立横向滚动代码区
            ScrollView(.horizontal, showsIndicators: true) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(highlightedLines.enumerated()), id: \.offset) { idx, highlightedLine in
                        let lineNum = idx + 1
                        let isSelected = isLineSelected(lineNum, start: hlStart, end: hlEnd)

                        Text(highlightedLine.characters.isEmpty ? AttributedString(" ") : highlightedLine)
                            .font(.system(size: 13, design: .monospaced))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .padding(.leading, 10)
                            .padding(.trailing, 16)
                            .frame(maxWidth: .infinity, minHeight: fixedRowHeight, maxHeight: fixedRowHeight, alignment: .leading)
                            .background(isSelected ? highlightBg : Color.clear)
                    }
                }
                .frame(minWidth: minCodeWidth, alignment: .leading)
                .textSelection(.enabled)
            }
        }
    }

    private func wrappedCodeList(
        hlStart: Int?,
        hlEnd: Int?,
        gutterWidth: CGFloat,
        gutterColumnWidth: CGFloat,
        accent: Color,
        highlightBg: Color
    ) -> some View {
        let gutterMuted = LiquidGlassTheme.neutralMetaAccent(for: colorScheme).opacity(0.75)

        return LazyVStack(alignment: .leading, spacing: 0) {
            ForEach(Array(highlightedLines.enumerated()), id: \.offset) { idx, highlightedLine in
                let lineNum = idx + 1
                let isSelected = isLineSelected(lineNum, start: hlStart, end: hlEnd)

                HStack(alignment: .top, spacing: 0) {
                    Text("\(lineNum)")
                        .font(.system(size: 12.5, design: .monospaced))
                        .foregroundStyle(isSelected ? accent : gutterMuted)
                        .lineLimit(1)
                        .frame(width: gutterWidth, alignment: .trailing)
                        .padding(.leading, 8)
                        .padding(.trailing, 6)

                    Text(highlightedLine.characters.isEmpty ? AttributedString(" ") : highlightedLine)
                        .font(.system(size: 13, design: .monospaced))
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, 10)
                        .padding(.trailing, 16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.vertical, 1.8)
                .background(isSelected ? highlightBg : Color.clear)
                .overlay(alignment: .leading) {
                    if isSelected {
                        Rectangle()
                            .fill(accent)
                            .frame(width: 2.5)
                    }
                }
                .id(lineNum)
            }
        }
        .overlay(alignment: .leading) {
            Rectangle()
                .fill(LiquidGlassTheme.cardBorder(for: colorScheme))
                .frame(width: 0.5)
                .padding(.leading, gutterColumnWidth - 0.5)
        }
        .textSelection(.enabled)
    }
}

// MARK: - 2. Turn / Step Unified Diff Review Sheet

enum DiffReviewRequest: Identifiable, Equatable {
    case turn(conversationId: String, summary: TurnDiffSummary, initialUri: String?)
    case step(conversationId: String, stepIndex: Int, fileUri: String?, fileName: String)

    var id: String {
        switch self {
        case .turn(let cid, let summary, let uri):
            return "turn-\(cid)-\(summary.turnEndIndex)-\(uri ?? "all")"
        case .step(let cid, let stepIdx, let uri, _):
            return "step-\(cid)-\(stepIdx)-\(uri ?? "")"
        }
    }
}

struct DiffReviewSheet: View {
    let request: DiffReviewRequest
    var onOpenFullFile: ((FilePreviewTarget) -> Void)? = nil

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    @State private var selectedFileUri: String = ""
    @State private var diffDoc: DiffDocumentResponse?
    @State private var highlightedHunks: [[AttributedString]] = []
    @State private var isLoading = true
    @State private var errorText: String?
    @State private var softWrap = false
    @State private var loadTask: Task<Void, Never>?

    private var diffHighlightKey: String {
        guard let doc = diffDoc else { return "none" }
        return "\(doc.id)|\(doc.language)|\(colorScheme == .dark ? "d" : "l")"
    }

    private var filesList: [TurnDiffFileStat] {
        switch request {
        case .turn(_, let summary, _):
            return summary.files
        case .step:
            return []
        }
    }

    private var navTitle: String {
        if let doc = diffDoc, !doc.fileName.isEmpty {
            return doc.fileName
        }
        switch request {
        case .turn(_, let summary, _):
            return "审查 \(summary.files.count) 个文件变更"
        case .step(_, _, _, let fileName):
            return fileName
        }
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if filesList.count > 1 {
                    fileSelectorBar
                    Divider().opacity(0.45)
                }

                if let doc = diffDoc {
                    diffMetaBanner(doc)
                    Divider().opacity(0.45)
                }

                Group {
                    if isLoading {
                        VStack(spacing: 12) {
                            ProgressView()
                            Text("正在拉取代码变更对比…")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else if let errorText {
                        ContentUnavailableView(
                            "暂无可展示的 Diff",
                            systemImage: "exclamationmark.triangle",
                            description: Text(errorText)
                        )
                    } else if let doc = diffDoc {
                        if doc.hunks.isEmpty {
                            ContentUnavailableView(
                                "无文本差异",
                                systemImage: "checkmark.circle",
                                description: Text("该文件未检测到可显示的文本行变更")
                            )
                        } else {
                            diffHunksScrollView(doc)
                        }
                    }
                }
            }
            .navigationTitle(navTitle)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    if diffDoc != nil {
                        Button {
                            softWrap.toggle()
                        } label: {
                            Image(systemName: softWrap ? "arrow.turn.down.left" : "arrow.left.and.right")
                                .foregroundStyle(softWrap ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .primary)
                        }
                        .accessibilityLabel(softWrap ? "关闭自动换行" : "开启自动换行")
                    }

                    if let doc = diffDoc, !doc.uri.isEmpty, let onOpenFullFile {
                        Button {
                            let target = FilePreviewTarget(
                                uri: doc.uri,
                                displayName: doc.fileName,
                                startLine: doc.hunks.first?.newStart,
                                endLine: nil
                            )
                            onOpenFullFile(target)
                        } label: {
                            Image(systemName: "doc.text")
                        }
                        .accessibilityLabel("查看完整文件")
                    }
                }
            }
        }
        .task(id: request.id) {
            let initialTarget: String
            switch request {
            case .turn(_, let summary, let initialUri):
                initialTarget = initialUri ?? summary.files.first?.uri ?? ""
            case .step(_, _, let uri, _):
                initialTarget = uri ?? ""
            }
            selectedFileUri = initialTarget
            startLoadingDiff(targetUri: initialTarget)
        }
        .onDisappear {
            loadTask?.cancel()
            loadTask = nil
        }
        .task(id: diffHighlightKey) {
            guard let doc = diffDoc, !doc.hunks.isEmpty else {
                highlightedHunks = []
                return
            }
            let hunkTexts = doc.hunks.map { $0.lines.map(\.text) }
            let lang = doc.language
            let scheme = colorScheme
            let computed = await Task.detached(priority: .userInitiated) {
                hunkTexts.map { lines in
                    SyntaxHighlighter.highlightLines(lines, language: lang, colorScheme: scheme)
                }
            }.value
            guard !Task.isCancelled else { return }
            highlightedHunks = computed
        }
    }

    private func startLoadingDiff(targetUri: String) {
        loadTask?.cancel()
        loadTask = Task {
            await loadCurrentDiff(targetUri: targetUri)
        }
    }

    private var fileSelectorBar: some View {
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let accentSubtle = LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme)
        let addText = LiquidGlassTheme.successText(for: colorScheme)
        let delText = LiquidGlassTheme.dangerText(for: colorScheme)

        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(filesList) { file in
                    let isSelected = file.uri == selectedFileUri
                    Button {
                        guard selectedFileUri != file.uri else { return }
                        UIImpactFeedbackGenerator(style: .light).impactOccurred()
                        selectedFileUri = file.uri
                        startLoadingDiff(targetUri: file.uri)
                    } label: {
                        HStack(spacing: 5) {
                            FileTypeMicroIcon(fileName: file.fileName, size: 13.5)
                            Text(file.fileName)
                                .font(.system(size: 12.5, weight: isSelected ? .semibold : .medium))
                                .foregroundStyle(isSelected ? accent : .secondary)
                                .lineLimit(1)
                            if file.additions > 0 {
                                Text("+\(file.additions)")
                                    .font(.system(size: 11, weight: .semibold, design: .monospaced))
                                    .foregroundStyle(addText)
                            }
                            if file.deletions > 0 {
                                Text("-\(file.deletions)")
                                    .font(.system(size: 11, weight: .semibold, design: .monospaced))
                                    .foregroundStyle(delText)
                            }
                        }
                        .padding(.horizontal, 11)
                        .padding(.vertical, 6)
                        .background(
                            Capsule()
                                .fill(isSelected ? accentSubtle : LiquidGlassTheme.cardSurfaceNested(for: colorScheme))
                        )
                        .overlay(
                            Capsule()
                                .strokeBorder(
                                    isSelected
                                        ? accent.opacity(colorScheme == .dark ? 0.40 : 0.48)
                                        : LiquidGlassTheme.cardBorder(for: colorScheme),
                                    lineWidth: 0.75
                                )
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
        }
    }

    private func diffMetaBanner(_ doc: DiffDocumentResponse) -> some View {
        HStack(spacing: 8) {
            FileTypeMicroIcon(fileName: doc.fileName, size: 14)
            Text(doc.relativePath.isEmpty ? doc.fileName : doc.relativePath)
                .font(.system(size: 12, design: .monospaced))
                .foregroundStyle(.secondary)
                .lineLimit(1)
                .truncationMode(.head)

            Spacer(minLength: 6)

            HStack(spacing: 6) {
                if doc.additions > 0 {
                    Text("+\(doc.additions)")
                        .foregroundStyle(LiquidGlassTheme.successText(for: colorScheme))
                }
                if doc.deletions > 0 {
                    Text("-\(doc.deletions)")
                        .foregroundStyle(LiquidGlassTheme.dangerText(for: colorScheme))
                }
            }
            .font(.system(size: 12, weight: .semibold, design: .monospaced))
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme))
    }

    private func diffHunksScrollView(_ doc: DiffDocumentResponse) -> some View {
        GeometryReader { geo in
            ScrollView(.vertical) {
                if softWrap {
                    diffHunksBody(doc)
                } else {
                    ScrollView(.horizontal, showsIndicators: true) {
                        diffHunksBody(doc)
                            .frame(minWidth: geo.size.width, alignment: .leading)
                    }
                }
            }
        }
    }

    private func diffHunksBody(_ doc: DiffDocumentResponse) -> some View {
        let addBg = LiquidGlassTheme.diffAddBackground(for: colorScheme)
        let delBg = LiquidGlassTheme.diffDeleteBackground(for: colorScheme)
        let addFg = LiquidGlassTheme.successText(for: colorScheme)
        let delFg = LiquidGlassTheme.dangerText(for: colorScheme)
        let neutralGutter = LiquidGlassTheme.neutralMetaAccent(for: colorScheme).opacity(0.75)
        let hunkBg = LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme)
        let hunkFg = LiquidGlassTheme.adaptiveAccent(for: colorScheme)

        return LazyVStack(alignment: .leading, spacing: 0) {
            ForEach(Array(doc.hunks.enumerated()), id: \.offset) { hunkIdx, hunk in
                let highlightedHunkLines = hunkIdx < highlightedHunks.count ? highlightedHunks[hunkIdx] : []
                Text(hunk.header)
                    .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(hunkFg)
                    .lineLimit(softWrap ? nil : 1)
                    .fixedSize(horizontal: !softWrap, vertical: softWrap)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 5)
                    .background(hunkBg)

                ForEach(Array(hunk.lines.enumerated()), id: \.offset) { lineIdx, line in
                    let isAdd = line.type == "add"
                    let isDel = line.type == "delete"
                    let rowBg: Color = isAdd ? addBg : (isDel ? delBg : .clear)
                    let marker = isAdd ? "+" : (isDel ? "-" : " ")
                    let markerColor: Color = isAdd ? addFg : (isDel ? delFg : .clear)
                    let lineNumText: String = {
                        if isDel {
                            return line.oldLine.map(String.init) ?? ""
                        }
                        return (line.newLine ?? line.oldLine).map(String.init) ?? ""
                    }()
                    let lineNumColor: Color = isAdd
                        ? addFg.opacity(0.85)
                        : (isDel ? delFg.opacity(0.85) : neutralGutter)
                    let codeText: AttributedString = {
                        if lineIdx < highlightedHunkLines.count {
                            let attr = highlightedHunkLines[lineIdx]
                            return attr.characters.isEmpty ? AttributedString(" ") : attr
                        }
                        return AttributedString(line.text.isEmpty ? " " : line.text)
                    }()

                    HStack(alignment: .top, spacing: 0) {
                        // 移动端单列智能行号（36pt）+ 增删符号（14pt）= 50pt
                        Text(lineNumText)
                            .font(.system(size: 11.5, design: .monospaced))
                            .foregroundStyle(lineNumColor)
                            .lineLimit(1)
                            .frame(width: 34, alignment: .trailing)
                            .padding(.leading, 2)

                        Text(marker)
                            .font(.system(size: 12.5, weight: .bold, design: .monospaced))
                            .foregroundStyle(markerColor)
                            .frame(width: 14, alignment: .center)

                        Text(codeText)
                            .font(.system(size: 12.5, design: .monospaced))
                            .lineLimit(softWrap ? nil : 1)
                            .fixedSize(horizontal: !softWrap, vertical: softWrap)
                            .padding(.leading, 4)
                            .padding(.trailing, 16)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .padding(.vertical, 1.8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(rowBg)
                }
            }

            if doc.truncated {
                Text("变更行数较多，当前展示前 1400 行差异")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .padding(14)
            }
        }
        .padding(.bottom, 20)
        .textSelection(.enabled)
    }

    private func loadCurrentDiff(targetUri: String) async {
        isLoading = true
        errorText = nil
        highlightedHunks = []
        do {
            let loaded: DiffDocumentResponse
            switch request {
            case .turn(let cid, let summary, _):
                guard !targetUri.isEmpty else {
                    if selectedFileUri == targetUri {
                        errorText = "未找到变更文件"
                        isLoading = false
                    }
                    return
                }
                loaded = try await appState.fetchTurnDiff(
                    conversationId: cid,
                    stepIndex: summary.turnEndIndex,
                    fileUri: targetUri
                )
            case .step(let cid, let stepIndex, let uri, _):
                loaded = try await appState.fetchStepDiff(
                    conversationId: cid,
                    stepIndex: stepIndex,
                    fileUri: uri
                )
            }
            guard !Task.isCancelled && selectedFileUri == targetUri else { return }
            diffDoc = loaded
            isLoading = false
        } catch is CancellationError {
            return
        } catch {
            guard !Task.isCancelled && selectedFileUri == targetUri else { return }
            errorText = error.localizedDescription
            isLoading = false
        }
    }
}

// MARK: - 3. Fullscreen Media Image Lightbox Sheet

struct MediaLightboxTarget: Identifiable, Equatable {
    let id = UUID()
    let uri: String
    let title: String
}

struct MediaLightboxSheet: View {
    let target: MediaLightboxTarget

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @State private var image: UIImage?
    @State private var isLoading = true
    @State private var scale: CGFloat = 1.0
    @State private var settledScale: CGFloat = 1.0
    @State private var offset: CGSize = .zero
    @State private var settledOffset: CGSize = .zero

    var body: some View {
        NavigationStack {
            ZStack {
                Color.black.ignoresSafeArea()
                if isLoading {
                    ProgressView()
                        .tint(.white)
                } else if let image {
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFit()
                        .scaleEffect(scale)
                        .offset(offset)
                        .gesture(
                            MagnifyGesture()
                                .onChanged { value in
                                    let proposed = settledScale * value.magnification
                                    scale = max(0.85, min(5.0, proposed))
                                }
                                .onEnded { _ in
                                    if scale <= 1.05 {
                                        withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
                                            scale = 1.0
                                            settledScale = 1.0
                                            offset = .zero
                                            settledOffset = .zero
                                        }
                                    } else {
                                        settledScale = min(4.5, scale)
                                        if scale != settledScale {
                                            withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
                                                scale = settledScale
                                            }
                                        }
                                    }
                                }
                        )
                        .simultaneousGesture(
                            DragGesture()
                                .onChanged { value in
                                    guard scale > 1.02 else { return }
                                    offset = CGSize(
                                        width: settledOffset.width + value.translation.width,
                                        height: settledOffset.height + value.translation.height
                                    )
                                }
                                .onEnded { _ in
                                    guard scale > 1.02 else {
                                        offset = .zero
                                        settledOffset = .zero
                                        return
                                    }
                                    let maxShift = (scale - 1.0) * 260
                                    let clamped = CGSize(
                                        width: min(maxShift, max(-maxShift, offset.width)),
                                        height: min(maxShift, max(-maxShift, offset.height))
                                    )
                                    settledOffset = clamped
                                    if clamped != offset {
                                        withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
                                            offset = clamped
                                        }
                                    }
                                }
                        )
                        .onTapGesture(count: 2) {
                            withAnimation(.spring(response: 0.28, dampingFraction: 0.84)) {
                                if settledScale > 1.2 {
                                    scale = 1.0
                                    settledScale = 1.0
                                    offset = .zero
                                    settledOffset = .zero
                                } else {
                                    scale = 2.2
                                    settledScale = 2.2
                                }
                            }
                        }
                } else {
                    ContentUnavailableView("图片加载失败", systemImage: "photo")
                        .foregroundStyle(.white)
                }
            }
            .navigationTitle(target.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbarColorScheme(.dark, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
            }
        }
        .task(id: target.uri) {
            isLoading = true
            scale = 1.0
            settledScale = 1.0
            offset = .zero
            settledOffset = .zero
            if let data = await appState.fetchMediaData(uri: target.uri) {
                image = UIImage(data: data)
            }
            isLoading = false
        }
    }
}

// MARK: - 4. Subagent Read-Only Preview Sheet

struct SubagentPreviewTarget: Identifiable, Equatable {
    let conversationId: String
    let roleTitle: String
    var id: String { conversationId }
}

struct SubagentSessionSheet: View {
    let target: SubagentPreviewTarget
    let onOpenFile: (FilePreviewTarget) -> Void
    var onSelectArtifact: ((ArtifactItem) -> Void)? = nil
    var onOpenDiff: ((DiffReviewRequest) -> Void)? = nil
    var onOpenMedia: ((MediaLightboxTarget) -> Void)? = nil
    var onOpenSubagent: ((SubagentPreviewTarget) -> Void)? = nil

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var messages: [ChatMessage] = []
    @State private var isLoading = true
    @State private var errorText: String?

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                Group {
                    if isLoading {
                        VStack(spacing: 10) {
                            ProgressView()
                            Text("正在加载子代理记录…")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else if let errorText {
                        ContentUnavailableView("加载失败", systemImage: "exclamationmark.triangle", description: Text(errorText))
                    } else if messages.isEmpty {
                        ContentUnavailableView("暂无子代理输出", systemImage: "sparkles")
                    } else {
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 18) {
                                ForEach(messages) { msg in
                                    DesktopTurnView(
                                        message: msg,
                                        conversationId: target.conversationId,
                                        glassStyle: appState.preferences.glassMaterial,
                                        showLineNumbers: appState.preferences.showCodeLineNumbers,
                                        isActiveStreamingTurn: false,
                                        onSelectArtifact: { artifact in
                                            onSelectArtifact?(artifact)
                                        },
                                        onOpenFile: onOpenFile,
                                        onOpenDiff: { diffReq in
                                            onOpenDiff?(diffReq)
                                        },
                                        onOpenMedia: { mediaTarget in
                                            onOpenMedia?(mediaTarget)
                                        },
                                        onOpenSubagent: { nestedTarget in
                                            onOpenSubagent?(nestedTarget)
                                        },
                                        onDecideApproval: { _, _ in },
                                        onRetrySend: { _ in }
                                    )
                                }
                            }
                            .padding(16)
                        }
                    }
                }
            }
            .navigationTitle(target.roleTitle)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
            }
        }
        .task(id: target.conversationId) {
            isLoading = true
            do {
                messages = try await appState.fetchConversationMessagesSnapshot(for: target.conversationId)
            } catch {
                errorText = error.localizedDescription
            }
            isLoading = false
        }
    }
}
