import SwiftUI

/// 执行过程分层抽屉：集中查看思考摘要与全部工具步骤（支持点开代码文件/命令输出）
struct WatchExecutionStepsSheet: View {
    let message: ChatMessage
    let onOpenFile: (String, Int?, Int?) -> Void

    @State private var expandedToolIds: Set<String> = []

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 9) {
                    let thinking = message.thinking.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !thinking.isEmpty {
                        VStack(alignment: .leading, spacing: 5) {
                            HStack(spacing: 5) {
                                Image(systemName: "brain.head.profile")
                                    .font(.system(size: 11.5, weight: .semibold))
                                    .foregroundStyle(WatchTheme.energyViolet)
                                Text("思考过程")
                                    .font(.system(size: 12, weight: .semibold))
                                Spacer()
                                if let dur = message.thinkingDurationSeconds, dur > 0 {
                                    Text("\(Int(dur.rounded()))s")
                                        .font(.system(size: 10.5, design: .rounded))
                                        .monospacedDigit()
                                        .foregroundStyle(.secondary)
                                }
                            }
                            Text(thinking)
                                .font(.system(size: 11.5))
                                .foregroundStyle(.secondary)
                                .lineSpacing(1.5)
                        }
                        .watchCard(cornerRadius: 13, padding: 9)
                    }

                    if !message.toolCalls.isEmpty {
                        Text("执行步骤 (\(message.toolCalls.count))")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(.secondary)
                            .padding(.horizontal, 2)

                        ForEach(message.toolCalls) { tool in
                            toolStepCard(tool)
                        }
                    }
                }
                .padding(.horizontal, WatchTheme.horizontalPadding)
                .padding(.bottom, 14)
            }
            .background(WatchAmbientBackground())
            .navigationTitle("执行过程")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private func toolStepCard(_ tool: ToolCallItem) -> some View {
        let isExpanded = expandedToolIds.contains(tool.id)
        return VStack(alignment: .leading, spacing: 5) {
            Button {
                WatchHaptics.tap()
                withAnimation(.snappy(duration: 0.2)) {
                    if isExpanded {
                        expandedToolIds.remove(tool.id)
                    } else {
                        expandedToolIds.insert(tool.id)
                    }
                }
            } label: {
                HStack(alignment: .top, spacing: 6) {
                    statusIcon(for: tool.status)
                        .padding(.top, 2)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(tool.summary.isEmpty ? tool.name : tool.summary)
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(.primary)
                            .multilineTextAlignment(.leading)
                        HStack(spacing: 5) {
                            Text(tool.name)
                                .font(.system(size: 9.5, design: .monospaced))
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                            if let add = tool.diffAdditions, add > 0 {
                                Text("+\(add)")
                                    .font(.system(size: 9.5, weight: .bold, design: .monospaced))
                                    .foregroundStyle(WatchTheme.diffAddGreen)
                            }
                            if let del = tool.diffDeletions, del > 0 {
                                Text("-\(del)")
                                    .font(.system(size: 9.5, weight: .bold, design: .monospaced))
                                    .foregroundStyle(WatchTheme.diffDelRed)
                            }
                        }
                    }
                    Spacer(minLength: 2)
                    Image(systemName: "chevron.right")
                        .font(.system(size: 9, weight: .semibold))
                        .foregroundStyle(.tertiary)
                        .rotationEffect(.degrees(isExpanded ? 90 : 0))
                        .padding(.top, 3)
                }
            }
            .buttonStyle(.plain)

            if isExpanded {
                if !tool.arguments.isEmpty {
                    Text(tool.arguments)
                        .font(.system(size: 10, design: .monospaced))
                        .foregroundStyle(.secondary)
                        .lineLimit(6)
                        .padding(6)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(WatchTheme.codeBlockSurface, in: RoundedRectangle(cornerRadius: 7))
                }
                if let out = tool.output, !out.isEmpty {
                    Text(out)
                        .font(.system(size: 10, design: .monospaced))
                        .foregroundStyle(Color(white: 0.86))
                        .lineLimit(8)
                        .padding(6)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(WatchTheme.codeBlockSurface, in: RoundedRectangle(cornerRadius: 7))
                }
                if let uri = tool.fileUri, !uri.isEmpty {
                    Button {
                        WatchHaptics.tap()
                        onOpenFile(uri, tool.startLine, tool.endLine)
                    } label: {
                        Label("查看关联文件", systemImage: "doc.text")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(WatchTheme.brandCyan)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 5)
                            .background(WatchTheme.brandCyan.opacity(0.14), in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .watchCard(cornerRadius: 12, padding: 8)
    }

    @ViewBuilder
    private func statusIcon(for status: ToolExecutionStatus) -> some View {
        switch status {
        case .running:
            ProgressView().controlSize(.mini)
        case .completed:
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 11))
                .foregroundStyle(WatchTheme.onlineGreen)
        case .failed, .rejected:
            Image(systemName: "xmark.circle.fill")
                .font(.system(size: 11))
                .foregroundStyle(WatchTheme.dangerRed)
        case .awaitingApproval:
            Image(systemName: "hand.raised.fill")
                .font(.system(size: 11))
                .foregroundStyle(WatchTheme.warningAmber)
        }
    }
}

/// 产物详情快览（支持按需拉取 fileUri 完整 Markdown）
struct WatchArtifactDetailView: View {
    let artifact: ArtifactItem
    @Environment(WatchAppState.self) private var appState
    @State private var loadedContent: String?
    @State private var isLoading = false

    private var effectiveContent: String {
        if let loadedContent, !loadedContent.isEmpty { return loadedContent }
        if !artifact.content.isEmpty { return artifact.content }
        return artifact.summary ?? ""
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    if artifact.requestFeedback == true {
                        Label("桌面端等待你审阅", systemImage: "hand.raised.fill")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(WatchTheme.warningAmber)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(WatchTheme.warningAmber.opacity(0.16), in: Capsule())
                    }

                    if isLoading {
                        ProgressView("加载产物正文…")
                            .font(.system(size: 11.5))
                            .frame(maxWidth: .infinity, alignment: .center)
                            .padding(.vertical, 16)
                    } else if effectiveContent.isEmpty {
                        Text("暂无可预览正文")
                            .font(.system(size: 12))
                            .foregroundStyle(.secondary)
                    } else {
                        WatchLiteMarkdownView(text: effectiveContent)
                    }
                }
                .padding(.horizontal, WatchTheme.horizontalPadding)
                .padding(.bottom, 14)
            }
            .background(WatchAmbientBackground())
            .navigationTitle(artifact.title)
            .navigationBarTitleDisplayMode(.inline)
            .task(id: artifact.id) {
                if artifact.content.isEmpty, let uri = artifact.fileUri, !uri.isEmpty {
                    isLoading = true
                    defer { isLoading = false }
                    if let resp = try? await appState.fetchFilePreview(uri: uri) {
                        loadedContent = resp.content
                    }
                }
            }
        }
    }
}

/// 轮次修改文件 Diff 审查视图（支持多文件切换与按需 Hunk 展开）
struct WatchTurnDiffSummaryView: View {
    let conversationId: String
    let summary: TurnDiffSummary

    @Environment(WatchAppState.self) private var appState
    @State private var selectedFile: TurnDiffFileStat?
    @State private var diffDoc: DiffDocumentResponse?
    @State private var errorMsg: String?
    @State private var isLoading = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 7) {
                    // 文件切换胶囊条
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 5) {
                            ForEach(summary.files) { file in
                                let isSel = selectedFile?.uri == file.uri
                                Button {
                                    WatchHaptics.tap()
                                    selectFile(file)
                                } label: {
                                    HStack(spacing: 4) {
                                        Text(file.fileName)
                                            .font(.system(size: 10.5, weight: isSel ? .bold : .medium))
                                            .lineLimit(1)
                                        Text("+\(file.additions)")
                                            .font(.system(size: 9.5, design: .monospaced))
                                            .foregroundStyle(isSel ? .white.opacity(0.9) : WatchTheme.diffAddGreen)
                                    }
                                    .foregroundStyle(isSel ? .white : .primary)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 5)
                                    .background(
                                        Capsule().fill(isSel ? WatchTheme.brandBlue : Color.white.opacity(0.10))
                                    )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    if isLoading {
                        ProgressView("加载差异…")
                            .font(.system(size: 11.5))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 20)
                    } else if let errorMsg {
                        WatchStatusPlaceholderCard(symbol: "doc.text.magnifyingglass", title: "暂无差异详情", subtitle: errorMsg)
                    } else if let doc = diffDoc {
                        HStack(spacing: 6) {
                            Text(doc.fileName.isEmpty ? "代码改动" : doc.fileName)
                                .font(.system(size: 11.5, weight: .semibold))
                                .lineLimit(1)
                            Spacer()
                            Text("+\(doc.additions)")
                                .font(.system(size: 10.5, weight: .bold, design: .monospaced))
                                .foregroundStyle(WatchTheme.diffAddGreen)
                            Text("-\(doc.deletions)")
                                .font(.system(size: 10.5, weight: .bold, design: .monospaced))
                                .foregroundStyle(WatchTheme.diffDelRed)
                        }
                        .watchCard(cornerRadius: 11, padding: 8)

                        ForEach(Array(doc.hunks.prefix(6).enumerated()), id: \.offset) { _, hunk in
                            VStack(alignment: .leading, spacing: 2) {
                                Text(hunk.header)
                                    .font(.system(size: 9.5, weight: .semibold, design: .monospaced))
                                    .foregroundStyle(WatchTheme.brandCyan)
                                    .lineLimit(1)
                                ForEach(Array(hunk.lines.prefix(28).enumerated()), id: \.offset) { _, line in
                                    Text(prefix(line.type) + line.text)
                                        .font(.system(size: 10, design: .monospaced))
                                        .foregroundStyle(color(line.type))
                                        .lineLimit(2)
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .watchCard(cornerRadius: 10, fill: WatchTheme.codeBlockSurface, padding: 7)
                        }
                    }
                }
                .padding(.horizontal, WatchTheme.horizontalPadding)
                .padding(.bottom, 14)
            }
            .background(WatchAmbientBackground())
            .navigationTitle("变更审查")
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                if selectedFile == nil, let first = summary.files.first {
                    selectFile(first)
                }
            }
        }
    }

    private func selectFile(_ file: TurnDiffFileStat) {
        selectedFile = file
        isLoading = true
        errorMsg = nil
        Task {
            do {
                let doc = try await appState.fetchTurnDiff(
                    conversationId: conversationId,
                    stepIndex: summary.turnEndIndex,
                    fileUri: file.uri
                )
                guard selectedFile?.uri == file.uri else { return }
                diffDoc = doc
                isLoading = false
            } catch {
                guard selectedFile?.uri == file.uri else { return }
                errorMsg = error.localizedDescription
                isLoading = false
            }
        }
    }

    private func prefix(_ type: String) -> String {
        switch type {
        case "add": return "+"
        case "del", "delete": return "-"
        default: return " "
        }
    }

    private func color(_ type: String) -> Color {
        switch type {
        case "add": return WatchTheme.diffAddGreen
        case "del", "delete": return WatchTheme.diffDelRed
        default: return .secondary
        }
    }
}
