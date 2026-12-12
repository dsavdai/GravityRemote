import SwiftUI

/// 手表轻量项目文件浏览器（带防乱序请求令牌，按需深入子目录，点文件即开代码快览）
struct WatchProjectFileBrowserView: View {
    let rootPath: String
    let projectName: String

    @Environment(WatchAppState.self) private var appState
    @State private var currentPath: String = ""
    @State private var response: FsBrowseResponse?
    @State private var isLoading = true
    @State private var errorMessage: String?
    @State private var requestSeq: Int = 0
    @State private var previewTarget: FsBrowseEntry?

    var body: some View {
        NavigationStack {
            List {
                if let resp = response, let parent = resp.parentPath, !parent.isEmpty, resp.currentPath != rootPath {
                    Button {
                        WatchHaptics.tap()
                        loadDirectory(path: parent)
                    } label: {
                        Label("返回上一级", systemImage: "arrow.turn.up.left")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(WatchTheme.brandCyan)
                    }
                }

                if isLoading && response == nil {
                    HStack {
                        Spacer()
                        ProgressView("读取目录…").font(.system(size: 11.5))
                        Spacer()
                    }
                } else if let errorMessage, response == nil {
                    WatchStatusPlaceholderCard(
                        symbol: "folder.badge.minus",
                        title: "无法读取目录",
                        subtitle: errorMessage,
                        actionTitle: "重试"
                    ) {
                        loadDirectory(path: currentPath.isEmpty ? rootPath : currentPath)
                    }
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                } else if let entries = response?.entries {
                    if entries.isEmpty {
                        Text("目录为空")
                            .font(.system(size: 12))
                            .foregroundStyle(.secondary)
                    } else {
                        // 唯一组合 key 杜绝同目录软链接指向同一路径冲突
                        ForEach(entries, id: \.uniqueWatchKey) { entry in
                            Button {
                                WatchHaptics.tap()
                                if entry.isDir {
                                    loadDirectory(path: entry.path)
                                } else {
                                    previewTarget = entry
                                }
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: entry.isDir ? "folder.fill" : "doc.text")
                                        .font(.system(size: 11.5))
                                        .foregroundStyle(entry.isDir ? WatchTheme.brandBlue : WatchTheme.brandCyan)
                                    Text(entry.name)
                                        .font(.system(size: 12, weight: entry.isDir ? .semibold : .regular))
                                        .lineLimit(1)
                                    Spacer(minLength: 2)
                                    if entry.isDir {
                                        Image(systemName: "chevron.right")
                                            .font(.system(size: 9))
                                            .foregroundStyle(.tertiary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(currentTitle)
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                if currentPath.isEmpty {
                    loadDirectory(path: rootPath)
                }
            }
            .sheet(item: $previewTarget) { entry in
                WatchFilePreviewView(uri: entry.uri, startLine: nil, endLine: nil)
                    .environment(appState)
            }
        }
    }

    private var currentTitle: String {
        guard !currentPath.isEmpty else { return projectName }
        let name = URL(fileURLWithPath: currentPath).lastPathComponent
        return name.isEmpty ? projectName : name
    }

    private func loadDirectory(path: String) {
        currentPath = path
        requestSeq += 1
        let mySeq = requestSeq
        isLoading = true
        errorMessage = nil

        Task {
            do {
                let res = try await appState.browseDirectory(path: path, dirsOnly: false, showHidden: false)
                guard mySeq == requestSeq else { return }
                response = res
                isLoading = false
            } catch {
                guard mySeq == requestSeq else { return }
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }
}

private extension FsBrowseEntry {
    var uniqueWatchKey: String {
        "\(name)|\(path)"
    }
}

/// 轻量代码与文件快览（手表限定渲染最多 250 行等宽无卡顿，支持行号高亮与 Markdown 渲染切换）
struct WatchFilePreviewView: View {
    let uri: String
    let startLine: Int?
    let endLine: Int?

    @Environment(WatchAppState.self) private var appState
    @State private var preview: FilePreviewResponse?
    @State private var isLoading = true
    @State private var errorMsg: String?
    @State private var wrapLines = true

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: 7) {
                        if isLoading {
                            ProgressView("读取文件…")
                                .font(.system(size: 11.5))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 24)
                        } else if let errorMsg {
                            WatchStatusPlaceholderCard(
                                symbol: "exclamationmark.triangle",
                                title: "预览失败",
                                subtitle: errorMsg
                            )
                        } else if let preview {
                            if preview.isBinary {
                                WatchStatusPlaceholderCard(
                                    symbol: "doc.zipper",
                                    title: "二进制文件",
                                    subtitle: "\(preview.fileName) 暂不支持手表端直接文本预览"
                                )
                            } else if preview.language.lowercased() == "markdown" || preview.fileName.lowercased().hasSuffix(".md") {
                                WatchLiteMarkdownView(text: String(preview.content.prefix(8000)))
                            } else {
                                let allLines = preview.content.split(separator: "\n", omittingEmptySubsequences: false)
                                let window = lineWindow(total: allLines.count)

                                HStack {
                                    Text(preview.language.isEmpty ? "TEXT" : preview.language.uppercased())
                                        .font(.system(size: 9.5, weight: .bold, design: .monospaced))
                                        .foregroundStyle(WatchTheme.brandCyan)
                                    Spacer()
                                    Text("L\(window.lowerBound + 1)–\(window.upperBound) / \(allLines.count)")
                                        .font(.system(size: 9.5, design: .rounded))
                                        .monospacedDigit()
                                        .foregroundStyle(.secondary)
                                }
                                .padding(.horizontal, 2)

                                Group {
                                    if wrapLines {
                                        codeLinesView(lines: allLines, range: window)
                                    } else {
                                        ScrollView(.horizontal, showsIndicators: true) {
                                            codeLinesView(lines: allLines, range: window)
                                        }
                                    }
                                }
                                .padding(6)
                                .background(WatchTheme.codeBlockSurface, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                        }
                    }
                    .padding(.horizontal, WatchTheme.horizontalPadding)
                    .padding(.bottom, 16)
                }
                .onChange(of: preview?.fileName) { _, _ in
                    if let target = startLine, target > 1 {
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) {
                            withAnimation(.easeOut(duration: 0.25)) {
                                proxy.scrollTo(max(1, target - 2), anchor: .top)
                            }
                        }
                    }
                }
            }
            .background(WatchAmbientBackground())
            .navigationTitle(preview?.fileName ?? "文件预览")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        WatchHaptics.tap()
                        wrapLines.toggle()
                    } label: {
                        Image(systemName: wrapLines ? "text.alignleft" : "arrow.left.and.right.text.vertical")
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(.white)
                    }
                }
            }
            .task(id: uri) {
                isLoading = true
                defer { isLoading = false }
                do {
                    preview = try await appState.fetchFilePreview(uri: uri, startLine: startLine, endLine: endLine)
                } catch {
                    errorMsg = error.localizedDescription
                }
            }
        }
    }

    private func lineWindow(total: Int) -> Range<Int> {
        guard total > 0 else { return 0..<0 }
        let maxLines = 220
        if total <= maxLines { return 0..<total }
        if let s = startLine, s > 1 {
            let startIdx = max(0, s - 12)
            let endIdx = min(total, startIdx + maxLines)
            return startIdx..<endIdx
        }
        return 0..<maxLines
    }

    private func codeLinesView(lines: [Substring], range: Range<Int>) -> some View {
        LazyVStack(alignment: .leading, spacing: 1.5) {
            ForEach(range, id: \.self) { idx in
                let lineNo = idx + 1
                let highlighted: Bool = {
                    guard let s = startLine else { return false }
                    let e = endLine ?? s
                    return lineNo >= s && lineNo <= e
                }()
                let rawLine = String(lines[idx])
                let displayLine = wrapLines ? Self.compactIndent(rawLine) : rawLine
                HStack(alignment: .top, spacing: 5) {
                    Text("\(lineNo)")
                        .font(.system(size: 9, design: .monospaced))
                        .monospacedDigit()
                        .foregroundStyle(highlighted ? WatchTheme.brandCyan : Color.secondary.opacity(0.65))
                        .frame(minWidth: 20, alignment: .trailing)
                    Text(displayLine)
                        .font(.system(size: 10, design: .monospaced))
                        .foregroundStyle(Color(white: 0.90))
                        .fixedSize(horizontal: !wrapLines, vertical: true)
                }
                .padding(.vertical, 1)
                .padding(.horizontal, 2)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(highlighted ? WatchTheme.brandBlue.opacity(0.26) : Color.clear, in: RoundedRectangle(cornerRadius: 4))
                .id(lineNo)
            }
        }
    }

    /// 自动换行模式下将 4 空格缩进视觉收敛为 2 空格，避免小屏代码被推成窄列
    private static func compactIndent(_ line: String) -> String {
        let leadingSpaces = line.prefix(while: { $0 == " " }).count
        guard leadingSpaces >= 4 else { return line }
        let reduced = String(repeating: " ", count: leadingSpaces / 2)
        return reduced + line.dropFirst(leadingSpaces)
    }
}

/// 对话内代码块的独立全屏阅读器（支持自动换行切换，单页最多 250 行防卡顿）
struct WatchInlineCodeFullscreenView: View {
    let language: String
    let code: String
    @State private var wrapLines = false

    var body: some View {
        let lines = Array(code.split(separator: "\n", omittingEmptySubsequences: false).prefix(250))
        NavigationStack {
            ScrollView {
                Group {
                    if wrapLines {
                        codeBody(lines)
                    } else {
                        ScrollView(.horizontal, showsIndicators: true) {
                            codeBody(lines)
                        }
                    }
                }
                .padding(7)
                .background(WatchTheme.codeBlockSurface, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .padding(.horizontal, WatchTheme.horizontalPadding)
                .padding(.bottom, 14)
            }
            .background(WatchAmbientBackground())
            .navigationTitle(language.isEmpty ? "代码块" : language.uppercased())
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        WatchHaptics.tap()
                        wrapLines.toggle()
                    } label: {
                        Image(systemName: wrapLines ? "text.alignleft" : "arrow.left.and.right.text.vertical")
                    }
                }
            }
        }
    }

    private func codeBody(_ lines: [Substring]) -> some View {
        LazyVStack(alignment: .leading, spacing: 1.5) {
            ForEach(Array(lines.enumerated()), id: \.offset) { idx, line in
                HStack(alignment: .top, spacing: 5) {
                    Text("\(idx + 1)")
                        .font(.system(size: 9.5, design: .monospaced))
                        .monospacedDigit()
                        .foregroundStyle(.tertiary)
                        .frame(minWidth: 20, alignment: .trailing)
                    Text(String(line))
                        .font(.system(size: 10.5, design: .monospaced))
                        .foregroundStyle(Color(white: 0.90))
                        .fixedSize(horizontal: !wrapLines, vertical: true)
                }
            }
        }
    }
}
