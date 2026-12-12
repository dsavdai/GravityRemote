import SwiftUI
import UIKit

private struct ChatScrollMetrics: Equatable {
    let isNearBottom: Bool
    let showScrollToBottomButton: Bool
}

private struct ComposerHeightPreferenceKey: PreferenceKey {
    static let defaultValue: CGFloat = 112
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

private enum ActiveChatSheet: Identifiable {
    case artifact(ArtifactItem)
    case filePreview(FilePreviewTarget)
    case diffReview(DiffReviewRequest)
    case mediaLightbox(MediaLightboxTarget)
    case subagent(SubagentPreviewTarget)
    case newConversation(projectId: String?)
    case projectFiles(ProjectSummary)

    var id: String {
        switch self {
        case .artifact(let a): return "artifact-\(a.id)"
        case .filePreview(let f): return "file-\(f.id)"
        case .diffReview(let d): return "diff-\(d.id)"
        case .mediaLightbox(let m): return "media-\(m.id.uuidString)"
        case .subagent(let s): return "subagent-\(s.id)"
        case .newConversation(let pid): return "newconv-\(pid ?? "global")"
        case .projectFiles(let p): return "projfiles-\(p.id)"
        }
    }
}

struct NativeChatView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme

    let conversation: RemoteConversation
    let embedsOwnNavigationChrome: Bool

    @State private var draft = ""
    @State private var pendingAttachments: [PendingComposerAttachment] = []
    @State private var selectedModel: AntigravityModel = .gemini4Neon
    @State private var selectedEffort: ThinkingEffortLevel = .high
    @State private var selectedOrchestratorPlanner: OrchestratorPlannerModel = .neon

    // 统一单 Sheet 状态机 + 无缝串联队列（彻底消除 5 并列 Sheet 冲突与 asyncAfter 竞态）
    @State private var activeSheet: ActiveChatSheet?
    @State private var pendingNextSheet: ActiveChatSheet?
    @State private var pushedSiblingConversation: RemoteConversation?
    @State private var showRenameAlert = false
    @State private var renameDraft = ""

    @State private var hasUserOverriddenModel = false
    @State private var isApplyingDetectedModel = false
    @State private var initializedConversationId: String?

    @State private var shouldAutoFollowBottom = true
    @State private var isUserScrolling = false
    @State private var showScrollToBottomButton = false
    @State private var hasCompletedInitialLoad = false
    @State private var pendingScrollToBottomNonce = 0
    @State private var lastAutoScrollAt: Date = .distantPast
    @State private var composerHeight: CGFloat = 116

    private var liveConversation: RemoteConversation {
        appState.conversations.first(where: { $0.id == conversation.id }) ?? conversation
    }

    private var linkedProject: ProjectSummary? {
        appState.project(for: liveConversation.metadata?.projectId)
    }

    private var projectDisplayName: String {
        appState.projectDisplayName(for: liveConversation)
    }

    private var messages: [ChatMessage] {
        appState.messages(for: conversation.id)
    }

    private var visibleMessages: [ChatMessage] {
        messages.filter { !($0.role == .assistant && !$0.hasVisibleAssistantContent) }
    }

    private var isLocalStreaming: Bool {
        appState.isStreaming(conversationId: conversation.id)
    }

    private var isRemoteRunning: Bool {
        liveConversation.runState.isActive
    }

    private var isEffectivelyActive: Bool {
        isLocalStreaming || isRemoteRunning
    }

    /// 全会话全局单蓝点仲裁：任一时刻整个对话视图最多只允许 1 条消息获得脉动蓝点授权。
    private var activePulseMessageId: String? {
        if let activeCompaction = visibleMessages.last(where: { $0.role == .system && $0.systemKind == "compaction" && $0.isStreaming }) {
            return activeCompaction.id
        }
        if let streamingAssistant = visibleMessages.last(where: { $0.role == .assistant && $0.isStreaming }) {
            return streamingAssistant.id
        }
        if isEffectivelyActive, let last = visibleMessages.last, last.role == .assistant {
            return last.id
        }
        return nil
    }

    private var isInitialLoading: Bool {
        visibleMessages.isEmpty && appState.isLoadingHistory(for: conversation.id)
    }

    private var historyError: String? {
        appState.historyError(for: conversation.id)
    }

    private var autoFollowSignature: String {
        guard let last = visibleMessages.last else { return "empty" }
        return "\(visibleMessages.count)|\(last.id)|\(last.content.count)|\(last.thinking.count)|\(last.toolCalls.count)|\(last.timelineSegments.count)|\(last.planSteps.count)|\(last.artifacts.count)"
    }

    private func presentSheet(_ sheet: ActiveChatSheet) {
        if activeSheet != nil {
            pendingNextSheet = sheet
            activeSheet = nil
        } else {
            activeSheet = sheet
        }
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            AmbientCanvasBackground()

            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 18) {
                        messagesBodyContent
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 12)
                }
                .scrollEdgeEffectStyle(.soft, for: .all)
                .scrollBounceBehavior(.always)
                .scrollDismissesKeyboard(.interactively)
                .onScrollPhaseChange { _, newPhase in
                    let active = (newPhase == .interacting || newPhase == .decelerating)
                    isUserScrolling = active
                    if newPhase == .interacting && showScrollToBottomButton {
                        shouldAutoFollowBottom = false
                    }
                }
                .onScrollGeometryChange(for: ChatScrollMetrics.self) { geo in
                    let distance = max(0, geo.contentSize.height + geo.contentInsets.bottom - (geo.contentOffset.y + geo.containerSize.height))
                    return ChatScrollMetrics(
                        isNearBottom: distance <= 52,
                        showScrollToBottomButton: distance > 220
                    )
                } action: { _, metrics in
                    if showScrollToBottomButton != metrics.showScrollToBottomButton {
                        showScrollToBottomButton = metrics.showScrollToBottomButton
                    }
                    // 仅在用户主动滚动离开底部时脱锁，避免流式输出内容撑高时误关闭自动跟随
                    if isUserScrolling && !metrics.isNearBottom {
                        shouldAutoFollowBottom = false
                    } else if metrics.isNearBottom && !isUserScrolling {
                        shouldAutoFollowBottom = true
                    }
                }
                .onChange(of: autoFollowSignature) { _, _ in
                    if appState.activeConversationId == conversation.id && !isEffectivelyActive && liveConversation.hasUnread {
                        appState.markConversationViewed(conversation.id)
                    }
                    guard (isEffectivelyActive || !hasCompletedInitialLoad), shouldAutoFollowBottom, !isUserScrolling else { return }
                    let now = Date()
                    guard now.timeIntervalSince(lastAutoScrollAt) >= 0.14 else { return }
                    lastAutoScrollAt = now
                    proxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                }
                .onChange(of: pendingScrollToBottomNonce) { _, _ in
                    shouldAutoFollowBottom = true
                    withAnimation(.spring(response: 0.32, dampingFraction: 0.88)) {
                        proxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                    }
                }
                // 保持原有液态玻璃悬浮回到底部按钮不变
                .overlay(alignment: .bottomTrailing) {
                    if !visibleMessages.isEmpty && showScrollToBottomButton {
                        Button {
                            shouldAutoFollowBottom = true
                            pendingScrollToBottomNonce &+= 1
                        } label: {
                            Image(systemName: "arrow.down")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundStyle(.primary)
                                .frame(width: 40, height: 40)
                        }
                        .buttonStyle(.plain)
                        .glassEffect(appState.preferences.glassMaterial.swiftUIGlass.interactive(), in: .circle)
                        .padding(.trailing, 16)
                        .padding(.bottom, max(124, composerHeight + 12))
                        .transition(.scale(scale: 0.8).combined(with: .opacity))
                    }
                }
                .task(id: conversation.id) {
                    hasCompletedInitialLoad = false
                    if initializedConversationId != conversation.id {
                        initializedConversationId = conversation.id
                        hasUserOverriddenModel = false
                    }
                    shouldAutoFollowBottom = true
                    isUserScrolling = false

                    // 若本地已有缓存，首帧立刻滚至最新位置，不出现空白卡顿
                    if !visibleMessages.isEmpty {
                        try? await Task.sleep(for: .milliseconds(30))
                        proxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                    }

                    if appState.effectiveBaseURL == nil && appState.selectedHost != nil {
                        await appState.connectActiveHost(silent: true)
                    }

                    async let historyTask: Void = appState.loadConversationHistory(for: conversation.id)
                    async let telemetryTask: Void = appState.loadConversationTelemetry(for: conversation.id)
                    _ = await (historyTask, telemetryTask)
                    // 进入会话并拿到最新记录后立即同步标记已查看，消除底部红底角标与未读提示
                    appState.markConversationViewed(conversation.id)

                    if !isUserScrolling && shouldAutoFollowBottom && !visibleMessages.isEmpty {
                        // 等待一帧让 VStack 完成真实布局高度计算后精准落底
                        try? await Task.sleep(for: .milliseconds(45))
                        proxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                    }
                    hasCompletedInitialLoad = true
                }
            }

            // 底部饱满一体化液态玻璃输入岛（保留原有质感，接入 `+` 图片/文件上传与运行中插队）
            MorphingComposerBar(
                text: $draft,
                attachments: $pendingAttachments,
                selectedModel: $selectedModel,
                selectedEffort: $selectedEffort,
                selectedOrchestratorPlanner: $selectedOrchestratorPlanner,
                placeholder: "输入信息",
                isStreaming: isEffectivelyActive,
                glassStyle: appState.preferences.glassMaterial,
                availablePlanners: appState.availableOrchestratorPlanners,
                telemetry: appState.telemetry(for: conversation.id),
                fallbackStudioOverview: appState.studioOverview,
                onInsertCompact: {
                    draft = "/compact "
                },
                onSend: sendCurrentDraft,
                onStop: {
                    appState.cancelNativeStream(for: conversation.id)
                }
            )
            .background(
                GeometryReader { geo in
                    Color.clear.preference(key: ComposerHeightPreferenceKey.self, value: geo.size.height)
                }
            )
        }
        .onPreferenceChange(ComposerHeightPreferenceKey.self) { height in
            if abs(height - composerHeight) > 2 {
                composerHeight = height
            }
        }
        .navigationTitle(embedsOwnNavigationChrome ? liveConversation.displayTitle : "")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .toolbar {
            if embedsOwnNavigationChrome {
                ToolbarItem(placement: .principal) {
                    VStack(spacing: 1) {
                        Text(liveConversation.displayTitle)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(.primary)
                            .lineLimit(1)

                        HStack(spacing: 4) {
                            if liveConversation.needsDecision {
                                Circle()
                                    .fill(LiquidGlassTheme.infoBlue)
                                    .frame(width: 6, height: 6)
                                Text(liveConversation.attentionLabel ?? "等待你的决策")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(LiquidGlassTheme.infoText(for: colorScheme))
                                    .lineLimit(1)
                            } else if liveConversation.isStandby {
                                Circle()
                                    .fill(LiquidGlassTheme.warningAmber)
                                    .frame(width: 6, height: 6)
                                Text(liveConversation.attentionLabel ?? "后台待命中")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(LiquidGlassTheme.warningText(for: colorScheme))
                                    .lineLimit(1)
                            } else {
                                AgyGlyph(
                                    kind: appState.isGlobalConversation(liveConversation) ? .globalOrbit : .workspaceFolder,
                                    size: 11.5,
                                    weight: 1.7
                                )
                                .foregroundStyle(appState.isGlobalConversation(liveConversation) ? .secondary : LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                Text(projectDisplayName)
                                    .font(.system(size: 11, weight: .medium))
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                    }
                    .frame(maxWidth: 230)
                }

                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Button("在此项目新建对话", systemImage: "square.and.pencil") {
                            let targetPid = appState.isGlobalConversation(liveConversation) ? nil : liveConversation.metadata?.projectId
                            presentSheet(.newConversation(projectId: targetPid))
                        }
                        if let proj = linkedProject, !proj.isGlobal, proj.hasExistingFolder {
                            Button("浏览项目文件", systemImage: "folder") {
                                presentSheet(.projectFiles(proj))
                            }
                        }
                        Divider()
                        Button("重命名会话", systemImage: "pencil") {
                            renameDraft = liveConversation.displayTitle
                            showRenameAlert = true
                        }
                        Button(liveConversation.isPinned ? "取消置顶" : "置顶会话", systemImage: "pin") {
                            Task { await appState.updateConversationAnnotations(conversationId: conversation.id, pinned: !liveConversation.isPinned) }
                        }
                        Button(liveConversation.isStarred ? "取消星标" : "星标会话", systemImage: "star") {
                            Task { await appState.updateConversationAnnotations(conversationId: conversation.id, starred: !liveConversation.isStarred) }
                        }
                        Divider()
                        Button("刷新对话记录", systemImage: "arrow.clockwise") {
                            Task {
                                async let historyTask: Void = appState.loadConversationHistory(for: conversation.id, force: true)
                                async let telemetryTask: Void = appState.loadConversationTelemetry(for: conversation.id)
                                _ = await (historyTask, telemetryTask)
                            }
                        }
                    } label: {
                        AgyGlyph(kind: .moreDots, size: 21, weight: 1.85)
                            .foregroundStyle(.primary)
                    }
                    .tint(.primary)
                }
            }
        }
        .navigationDestination(item: $pushedSiblingConversation) { conv in
            NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
        }
        .alert("重命名会话", isPresented: $showRenameAlert) {
            TextField("会话标题", text: $renameDraft)
            Button("取消", role: .cancel) {}
            Button("保存") {
                let title = renameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                if !title.isEmpty {
                    Task {
                        await appState.updateConversationAnnotations(conversationId: conversation.id, title: title)
                    }
                }
            }
        }
        .sheet(item: $activeSheet, onDismiss: {
            if let next = pendingNextSheet {
                pendingNextSheet = nil
                activeSheet = next
            }
        }) { sheet in
            switch sheet {
            case .artifact(let artifact):
                ArtifactViewerSheet(artifact: artifact) { fileTarget in
                    presentSheet(.filePreview(fileTarget))
                }
            case .filePreview(let target):
                FilePreviewSheet(target: target)
            case .diffReview(let req):
                DiffReviewSheet(request: req) { fullFileTarget in
                    presentSheet(.filePreview(fullFileTarget))
                }
            case .mediaLightbox(let target):
                MediaLightboxSheet(target: target)
            case .subagent(let target):
                SubagentSessionSheet(
                    target: target,
                    onOpenFile: { fileTarget in
                        presentSheet(.filePreview(fileTarget))
                    },
                    onSelectArtifact: { artifact in
                        presentSheet(.artifact(artifact))
                    },
                    onOpenDiff: { diffReq in
                        presentSheet(.diffReview(diffReq))
                    },
                    onOpenMedia: { mediaTarget in
                        presentSheet(.mediaLightbox(mediaTarget))
                    },
                    onOpenSubagent: { nestedTarget in
                        presentSheet(.subagent(nestedTarget))
                    }
                )
            case .newConversation(let pid):
                NewConversationSheet(initialProjectId: pid) { created in
                    pushedSiblingConversation = created
                }
            case .projectFiles(let proj):
                ProjectFileBrowserSheet(project: proj)
            }
        }
        .onAppear {
            if !hasUserOverriddenModel {
                if let detected = appState.detectedModel(for: conversation.id) {
                    applyDetectedModel(detected)
                } else {
                    isApplyingDetectedModel = true
                    selectedModel = appState.preferences.defaultModel
                    selectedEffort = appState.preferences.defaultEffort
                    selectedOrchestratorPlanner = appState.preferences.defaultOrchestratorPlanner
                    isApplyingDetectedModel = false
                }
            }
            appState.activeConversationId = conversation.id
            appState.viewingConversationId = conversation.id
        }
        .onChange(of: appState.detectedModel(for: conversation.id)) { _, detected in
            guard !hasUserOverriddenModel, let detected else { return }
            applyDetectedModel(detected)
        }
        .onChange(of: selectedModel) { _, _ in
            if !isApplyingDetectedModel {
                hasUserOverriddenModel = true
            }
        }
        .onChange(of: selectedEffort) { _, _ in
            if !isApplyingDetectedModel {
                hasUserOverriddenModel = true
            }
        }
        .onChange(of: selectedOrchestratorPlanner) { _, _ in
            if !isApplyingDetectedModel {
                hasUserOverriddenModel = true
            }
        }
        .onDisappear {
            if appState.viewingConversationId == conversation.id {
                appState.viewingConversationId = nil
            }
        }
    }

    @ViewBuilder
    private var messagesBodyContent: some View {
        if isInitialLoading {
            VStack(spacing: 12) {
                Spacer(minLength: 90)
                LivePulseDot(size: 8)
                Text("正在同步对话记录…")
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity)
        } else if visibleMessages.isEmpty, let err = historyError {
            VStack(spacing: 14) {
                Spacer(minLength: 72)
                Image(systemName: "wifi.exclamationmark")
                    .font(.system(size: 32, weight: .light))
                    .foregroundStyle(LiquidGlassTheme.warningAmber)
                Text("对话记录加载失败")
                    .font(.headline)
                Text(err)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)
                Button {
                    Task {
                        if !appState.directHealth.isConnected {
                            await appState.connectActiveHost(silent: true)
                        }
                        await appState.loadConversationHistory(for: conversation.id, force: true)
                        await appState.loadConversationTelemetry(for: conversation.id)
                    }
                } label: {
                    Label("重新加载", systemImage: "arrow.clockwise")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(colorScheme == .dark ? Color(white: 0.08) : .white)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 9)
                        .background(colorScheme == .dark ? Color(white: 0.90) : LiquidGlassTheme.brandBlue, in: Capsule())
                }
                .buttonStyle(.plain)
            }
            .frame(maxWidth: .infinity)
        } else if visibleMessages.isEmpty {
            emptyConversationHero
        } else {
            ForEach(Array(visibleMessages.enumerated()), id: \.element.id) { idx, message in
                if shouldShowTimeSeparator(at: idx) {
                    DesktopTimeSeparatorRow(date: message.createdAt)
                }

                DesktopTurnView(
                    message: message,
                    conversationId: conversation.id,
                    glassStyle: appState.preferences.glassMaterial,
                    showLineNumbers: appState.preferences.showCodeLineNumbers,
                    isActiveStreamingTurn: message.id == activePulseMessageId,
                    onSelectArtifact: { presentSheet(.artifact($0)) },
                    onOpenFile: { presentSheet(.filePreview($0)) },
                    onOpenDiff: { presentSheet(.diffReview($0)) },
                    onOpenMedia: { presentSheet(.mediaLightbox($0)) },
                    onOpenSubagent: { presentSheet(.subagent($0)) },
                    onDecideApproval: { approvalId, decision in
                        appState.resolveApproval(
                            conversationId: conversation.id,
                            messageId: message.id,
                            approvalId: approvalId,
                            decision: decision
                        )
                    },
                    onRetrySend: { failedMessage in
                        appState.retryFailedMessage(
                            conversationId: conversation.id,
                            userMessageId: failedMessage.id
                        )
                    }
                )
                .id(message.id)
            }
        }

        Color.clear
            .frame(height: max(116, composerHeight + 18))
            .id("chat-bottom-anchor")
    }

    private func shouldShowTimeSeparator(at index: Int) -> Bool {
        let msg = visibleMessages[index]
        guard msg.createdAt.timeIntervalSince1970 > 1_000_000 else { return false }
        if index == 0 { return true }
        let prev = visibleMessages[index - 1]
        guard prev.createdAt.timeIntervalSince1970 > 1_000_000 else { return false }
        // 严禁在用户提问与其紧随的助手回复之间插入时间分割线，避免长回合回复误拆成两段
        if prev.role == .user && msg.role == .assistant {
            return false
        }
        if !Calendar.current.isDate(msg.createdAt, inSameDayAs: prev.createdAt) {
            return true
        }
        let gap = msg.createdAt.timeIntervalSince(prev.createdAt)
        return gap >= 300
    }

    private func applyDetectedModel(_ detected: ConversationDetectedModel) {
        isApplyingDetectedModel = true
        selectedModel = detected.model
        selectedOrchestratorPlanner = detected.orchestratorPlanner
        selectedEffort = detected.model.clampedEffort(detected.effort, orchestratorPlanner: detected.orchestratorPlanner)
        isApplyingDetectedModel = false
    }

    private func sendCurrentDraft() {
        let text = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        let files = pendingAttachments
        guard !text.isEmpty || !files.isEmpty else { return }
        if appState.preferences.hapticFeedbackEnabled {
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        }
        draft = ""
        pendingAttachments = []
        shouldAutoFollowBottom = true
        pendingScrollToBottomNonce &+= 1
        appState.sendNativeMessage(
            text,
            in: conversation.id,
            model: selectedModel,
            effort: selectedEffort,
            orchestratorPlanner: selectedOrchestratorPlanner,
            attachments: files
        )
    }

    private var emptyConversationHero: some View {
        VStack(spacing: 12) {
            Spacer(minLength: 48)
            AntigravityAppIconBadge(size: 46)

            Text(liveConversation.displayTitle)
                .font(.title3.weight(.semibold))
                .multilineTextAlignment(.center)

            HStack(spacing: 5) {
                AgyGlyph(
                    kind: appState.isGlobalConversation(liveConversation) ? .globalOrbit : .workspaceFolder,
                    size: 12.5,
                    weight: 1.7
                )
                .foregroundStyle(appState.isGlobalConversation(liveConversation) ? .secondary : LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                Text(projectDisplayName)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 5)
            .background(Color.primary.opacity(0.06), in: Capsule())
        }
        .frame(maxWidth: .infinity)
    }
}

private struct ArtifactViewerSheet: View {
    let artifact: ArtifactItem
    let onOpenFile: (FilePreviewTarget) -> Void

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @State private var loadedContent: String = ""
    @State private var isLoading = false

    private var displayContent: String {
        !loadedContent.isEmpty ? loadedContent : artifact.content
    }

    var body: some View {
        NavigationStack {
            Group {
                if isLoading && displayContent.isEmpty {
                    ProgressView("正在加载文档内容…")
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollView {
                        MarkdownRenderView(
                            text: displayContent.isEmpty ? (artifact.summary ?? "暂无内容") : displayContent,
                            onOpenFile: onOpenFile
                        )
                        .padding(18)
                    }
                    .scrollEdgeEffectStyle(.soft, for: .all)
                }
            }
            .navigationTitle(artifact.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        UIPasteboard.general.string = displayContent
                    } label: {
                        Image(systemName: "doc.on.doc")
                    }
                }
            }
        }
        .task(id: artifact.id) {
            guard artifact.content.isEmpty, let uri = artifact.fileUri, !uri.isEmpty else { return }
            isLoading = true
            if let pv = try? await appState.fetchFilePreview(uri: uri) {
                loadedContent = pv.content
            }
            isLoading = false
        }
    }
}
