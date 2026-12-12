import SwiftUI

/// 手表原生实时对话页（支持语音听写 + 一键短语/Slash + 插队/急停 + 分层步骤/代码/Diff 快览 + 遥测）
struct WatchChatView: View {
    let conversation: RemoteConversation
    var initialScrollToBottom: Bool = true

    @Environment(WatchAppState.self) private var appState

    @State private var selectedModel: AntigravityModel = .gemini4Neon
    @State private var selectedEffort: ThinkingEffortLevel = .high
    @State private var selectedPlanner: OrchestratorPlannerModel = .neon
    @State private var hasUserOverriddenModel = false

    @State private var draftPrompt: String = ""
    @State private var activeSheet: ActiveChatSheet?
    @State private var isAutoFollowEnabled: Bool = true
    @State private var isNearBottom: Bool = true

    private enum ActiveChatSheet: Identifiable {
        case quickReply(isQueueing: Bool)
        case modelEffort
        case telemetry
        case executionSteps(ChatMessage)
        case filePreview(uri: String, startLine: Int?, endLine: Int?)
        case codeBlock(language: String, code: String)
        case artifact(ArtifactItem)
        case turnDiff(TurnDiffSummary)

        var id: String {
            switch self {
            case .quickReply(let q): return "quick-\(q)"
            case .modelEffort: return "model"
            case .telemetry: return "telemetry"
            case .executionSteps(let m): return "steps-\(m.id)"
            case .filePreview(let u, let s, _): return "file-\(u)-\(s ?? 0)"
            case .codeBlock(let l, let c): return "code-\(l)-\(c.count)"
            case .artifact(let a): return "art-\(a.id)"
            case .turnDiff(let summary): return "diff-\(summary.turnEndIndex)-\(summary.files.count)"
            }
        }
    }

    private var messages: [ChatMessage] {
        appState.messagesByConversation[conversation.id] ?? []
    }

    private var isRunning: Bool {
        appState.isConversationRunning(conversation.id)
    }

    private var telemetry: ConversationTelemetry? {
        appState.telemetryByConversation[conversation.id]
    }

    private var scrollSignature: String {
        let last = messages.last
        return "\(messages.count)-\(last?.id ?? "")-\(last?.content.count ?? 0)-\(last?.toolCalls.count ?? 0)-\(last?.isStreaming ?? false)"
    }

    private var pendingApprovalMessageId: String? {
        messages.last(where: { msg in
            msg.approvals.contains(where: { $0.decision == nil })
        })?.id
    }

    var body: some View {
        ScrollViewReader { proxy in
            ZStack(alignment: .bottomTrailing) {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 9) {
                        // 顶部紧凑控制条：模型胶囊 + 上下文遥测环
                        topCompactControlRow

                        // 有未处理权限审批时，顶部高优先级直达横幅（抬腕零滚找卡点）
                        if let approvalMsgId = pendingApprovalMessageId {
                            Button {
                                WatchHaptics.warning()
                                isAutoFollowEnabled = false
                                withAnimation(.snappy(duration: 0.25)) {
                                    proxy.scrollTo(approvalMsgId, anchor: .center)
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Image(systemName: "hand.raised.fill")
                                        .font(.system(size: 10.5, weight: .bold))
                                        .foregroundStyle(WatchTheme.warningAmber)
                                    Text("待确认权限 · 点此直达")
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(WatchTheme.warningAmber)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.85)
                                    Spacer(minLength: 2)
                                    Image(systemName: "chevron.down")
                                        .font(.system(size: 9.5, weight: .bold))
                                        .foregroundStyle(WatchTheme.warningAmber)
                                }
                                .padding(.horizontal, 9)
                                .padding(.vertical, 6)
                                .background(WatchTheme.warningAmber.opacity(0.16), in: Capsule())
                                .overlay(
                                    Capsule()
                                        .strokeBorder(WatchTheme.warningAmber.opacity(0.42), lineWidth: 0.7)
                                )
                            }
                            .buttonStyle(.plain)
                        }

                        // 按需翻阅更早消息
                        if appState.hasMoreMessagesByConversation[conversation.id] == true {
                            Button {
                                Task { await appState.loadEarlierMessages(conversationId: conversation.id) }
                            } label: {
                                HStack(spacing: 4) {
                                    Image(systemName: "clock.arrow.circlepath")
                                        .font(.system(size: 10.5))
                                    Text("加载更早消息")
                                        .font(.system(size: 11, weight: .medium))
                                }
                                .foregroundStyle(WatchTheme.brandBlue)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 6)
                                .background(WatchTheme.brandBlue.opacity(0.12), in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }

                        // 加载态 / 错误态 / 消息列表
                        if messages.isEmpty {
                            if appState.isLoadingHistoryFor.contains(conversation.id) {
                                HStack {
                                    Spacer()
                                    ProgressView("同步记录…")
                                        .font(.system(size: 11.5))
                                    Spacer()
                                }
                                .padding(.vertical, 22)
                            } else if let err = appState.historyErrorByConversation[conversation.id] {
                                WatchStatusPlaceholderCard(
                                    symbol: "exclamationmark.triangle",
                                    title: "加载失败",
                                    subtitle: err,
                                    actionTitle: "重试"
                                ) {
                                    Task { await appState.loadConversationHistory(conversationId: conversation.id, force: true) }
                                }
                            } else {
                                WatchStatusPlaceholderCard(
                                    symbol: "waveform",
                                    title: "随时开始对话",
                                    subtitle: "抬腕语音听写，或点击快捷指令直接发送给桌面端。"
                                )
                            }
                        } else {
                            ForEach(messages) { message in
                                WatchChatMessageRow(
                                    message: message,
                                    onRetryUserMessage: {
                                        appState.retryFailedMessage(
                                            conversationId: conversation.id,
                                            message: message,
                                            model: selectedModel,
                                            effort: selectedEffort,
                                            planner: selectedPlanner
                                        )
                                    },
                                    onOpenExecutionSteps: {
                                        activeSheet = .executionSteps(message)
                                    },
                                    onOpenFile: { uri, sLine, eLine in
                                        activeSheet = .filePreview(uri: uri, startLine: sLine, endLine: eLine)
                                    },
                                    onExpandCode: { lang, code in
                                        activeSheet = .codeBlock(language: lang, code: code)
                                    },
                                    onOpenArtifact: { art in
                                        activeSheet = .artifact(art)
                                    },
                                    onOpenTurnDiff: { summary in
                                        activeSheet = .turnDiff(summary)
                                    },
                                    onSubmitApproval: { approvalId, decision in
                                        Task {
                                            await appState.submitApproval(
                                                conversationId: conversation.id,
                                                messageId: message.id,
                                                approvalId: approvalId,
                                                decision: decision
                                            )
                                        }
                                    }
                                )
                                .id(message.id)
                            }
                        }

                        // 底部手表专属大触控输入与控制岛
                        bottomActionIsland
                            .id("watch-chat-bottom-anchor")
                    }
                    .padding(.horizontal, WatchTheme.horizontalPadding)
                    .padding(.bottom, 16)
                }
                .onScrollGeometryChange(for: Bool.self) { geo in
                    let maxOffset = max(0, geo.contentSize.height - geo.containerSize.height)
                    let distanceToBottom = maxOffset - (geo.contentOffset.y + geo.contentInsets.top)
                    return distanceToBottom < 48
                } action: { _, nearBottom in
                    isNearBottom = nearBottom
                    if !nearBottom && isAutoFollowEnabled {
                        isAutoFollowEnabled = false
                    } else if nearBottom && initialScrollToBottom {
                        isAutoFollowEnabled = true
                    }
                }
                .background(WatchAmbientBackground(tintColor: isRunning ? WatchTheme.brandBlue : Color.white))
                .onChange(of: scrollSignature) { _, _ in
                    if isRunning && isAutoFollowEnabled {
                        withAnimation(.easeOut(duration: 0.2)) {
                            proxy.scrollTo("watch-chat-bottom-anchor", anchor: .bottom)
                        }
                    }
                }
                .onAppear {
                    isAutoFollowEnabled = initialScrollToBottom
                    if initialScrollToBottom && !messages.isEmpty {
                        proxy.scrollTo("watch-chat-bottom-anchor", anchor: .bottom)
                    }
                }

                // 向上翻看历史时浮现晶莹回底按钮，绝不跟表冠抢滚动
                if !isNearBottom && !messages.isEmpty {
                    Button {
                        WatchHaptics.tap()
                        isAutoFollowEnabled = true
                        withAnimation(.snappy(duration: 0.25)) {
                            proxy.scrollTo("watch-chat-bottom-anchor", anchor: .bottom)
                        }
                    } label: {
                        Image(systemName: "arrow.down")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 30, height: 30)
                    }
                    .buttonStyle(.plain)
                    .watchGlassCapsule(appState.preferences.glassMaterial, tint: WatchTheme.brandBlue.opacity(0.65))
                    .padding(.trailing, 8)
                    .padding(.bottom, 8)
                    .transition(.scale.combined(with: .opacity))
                    .accessibilityLabel("回到底部")
                }
            }
        }
        .navigationTitle(conversation.displayTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    WatchHaptics.tap()
                    Task {
                        await appState.loadConversationHistory(conversationId: conversation.id, force: true)
                        await appState.loadConversationTelemetry(conversationId: conversation.id)
                    }
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(.white)
                }
            }
        }
        .onAppear {
            appState.activeViewingConversationId = conversation.id
            syncModelDefaultsIfNeeded()
        }
        .onDisappear {
            if appState.activeViewingConversationId == conversation.id {
                appState.activeViewingConversationId = nil
            }
        }
        .task(id: conversation.id) {
            await appState.loadConversationHistory(conversationId: conversation.id, force: false)
            syncModelDefaultsIfNeeded()
            await appState.loadConversationTelemetry(conversationId: conversation.id)
        }
        .sheet(item: $activeSheet) { sheet in
            switch sheet {
            case .quickReply(let isQueueing):
                WatchQuickReplySheet(isQueueing: isQueueing) { prompt in
                    activeSheet = nil
                    dispatchPrompt(prompt)
                }
                .environment(appState)

            case .modelEffort:
                WatchModelEffortSheet(
                    selectedModel: $selectedModel,
                    selectedEffort: $selectedEffort,
                    selectedPlanner: $selectedPlanner,
                    onManualChange: { hasUserOverriddenModel = true }
                )
                .environment(appState)

            case .telemetry:
                WatchTelemetrySheet(
                    telemetry: telemetry,
                    onSendCompact: {
                        activeSheet = nil
                        dispatchPrompt("/compact")
                    }
                )

            case .executionSteps(let msg):
                WatchExecutionStepsSheet(
                    message: msg,
                    onOpenFile: { uri, sLine, eLine in
                        activeSheet = .filePreview(uri: uri, startLine: sLine, endLine: eLine)
                    }
                )

            case .filePreview(let uri, let sLine, let eLine):
                WatchFilePreviewView(uri: uri, startLine: sLine, endLine: eLine)
                    .environment(appState)

            case .codeBlock(let language, let code):
                WatchInlineCodeFullscreenView(language: language, code: code)

            case .artifact(let art):
                WatchArtifactDetailView(artifact: art)
                    .environment(appState)

            case .turnDiff(let summary):
                WatchTurnDiffSummaryView(conversationId: conversation.id, summary: summary)
                    .environment(appState)
            }
        }
    }

    // MARK: - 顶部模型 & 遥测胶囊条

    private var topCompactControlRow: some View {
        HStack(spacing: 5) {
            Button {
                WatchHaptics.tap()
                activeSheet = .modelEffort
            } label: {
                HStack(spacing: 4) {
                    WatchOfficialModelLogo(model: selectedModel, size: 13)
                    Text(watchBadgeModelTitle)
                        .font(.system(size: 10.5, weight: .semibold))
                        .lineLimit(1)
                    if selectedModel.supportsAdjustableEffort || selectedModel == .orchestrator {
                        Text(selectedEffort.shortTitle)
                            .font(.system(size: 9.5, weight: .bold))
                            .foregroundStyle(selectedEffort == .extra || selectedEffort == .high ? WatchTheme.energyViolet : WatchTheme.brandCyan)
                    }
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 4.5)
                .background(Color.white.opacity(0.10), in: Capsule())
            }
            .buttonStyle(.plain)

            Spacer(minLength: 2)

            if let ctx = telemetry?.context {
                Button {
                    WatchHaptics.tap()
                    activeSheet = .telemetry
                } label: {
                    WatchContextRingBadge(
                        fraction: ctx.usedFraction,
                        isCompacting: ctx.isCompacting
                    )
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.top, 2)
    }

    // MARK: - 底部手表大触控操作岛（语音直输 + 一键快捷 + 运行中急停/插队）

    private var bottomActionIsland: some View {
        VStack(spacing: 6) {
            if isRunning {
                HStack(spacing: 5) {
                    Button {
                        appState.cancelStream(conversationId: conversation.id)
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "stop.fill")
                                .font(.system(size: 10.5, weight: .bold))
                            Text("停止")
                                .font(.system(size: 11.5, weight: .bold))
                        }
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                        .background(WatchTheme.dangerRed, in: Capsule())
                    }
                    .buttonStyle(.plain)

                    Button {
                        WatchHaptics.tap()
                        activeSheet = .quickReply(isQueueing: true)
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "text.insert")
                                .font(.system(size: 10.5, weight: .semibold))
                            Text("插队")
                                .font(.system(size: 11.5, weight: .semibold))
                        }
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                        .background(WatchTheme.brandBlue, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            } else {
                // 空闲态：原生语音直输 + 一键快捷指令圆钮
                HStack(spacing: 6) {
                    TextField("语音或输入指令…", text: $draftPrompt)
                        .font(.system(size: 12))
                        .onSubmit {
                            let text = draftPrompt.trimmingCharacters(in: .whitespacesAndNewlines)
                            guard !text.isEmpty else { return }
                            draftPrompt = ""
                            dispatchPrompt(text)
                        }

                    Button {
                        WatchHaptics.tap()
                        activeSheet = .quickReply(isQueueing: false)
                    } label: {
                        Image(systemName: "bolt.fill")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 34, height: 34)
                            .background(WatchTheme.brandBlue, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("快捷短语与指令")
                }
            }
        }
        .padding(.top, 4)
    }

    private var watchBadgeModelTitle: String {
        switch selectedModel {
        case .gemini4Neon: return "Neon"
        case .gemini4Carbon: return "Carbon"
        case .gemini4Hydrogen: return "1H"
        case .orchestrator: return "编排·\(selectedPlanner.shortTitle)"
        case .claudeOpus55: return "Opus 5.5"
        case .claudeSonnet55: return "Sonnet"
        }
    }

    private func dispatchPrompt(_ text: String) {
        appState.sendMessage(
            conversationId: conversation.id,
            prompt: text,
            model: selectedModel,
            effort: selectedEffort,
            planner: selectedPlanner
        )
    }

    private func syncModelDefaultsIfNeeded() {
        guard !hasUserOverriddenModel else { return }
        if let detected = appState.detectedModelByConversation[conversation.id] {
            selectedModel = detected.model
            selectedEffort = detected.effort
            if let p = detected.planner {
                selectedPlanner = p
            }
        } else {
            selectedModel = appState.preferences.defaultModel
            selectedEffort = appState.preferences.defaultEffort
            selectedPlanner = appState.preferences.defaultOrchestratorPlanner
        }
    }
}
