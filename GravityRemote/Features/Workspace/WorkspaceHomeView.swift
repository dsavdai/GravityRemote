import SwiftUI
import Charts

private enum WorkspaceRoute: Hashable {
    case runningConversations
    case conversation(RemoteConversation)
}

private struct WorkspaceComposerHeightPreferenceKey: PreferenceKey {
    static let defaultValue: CGFloat = 120
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

/// 首页工作台：Antigravity Studio 实时数据看台 + 底部液态玻璃输入岛
struct WorkspaceHomeView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme

    @State private var navPath = NavigationPath()
    @State private var showConnectionSwitcher = false
    @State private var quickPromptText = ""
    @State private var quickAttachments: [PendingComposerAttachment] = []
    @State private var quickModel: AntigravityModel = .gemini4Neon
    @State private var quickEffort: ThinkingEffortLevel = .high
    @State private var quickOrchestratorPlanner: OrchestratorPlannerModel = .neon
    @State private var hasInitializedQuickModel = false
    @State private var isCreatingQuickChat = false
    @State private var selectedHeatCell: StudioHeatCell?
    @State private var modelsExpanded = false
    @State private var headerScrollOffset: CGFloat = 0
    @State private var composerHeight: CGFloat = 120

    @Namespace private var studioTabNamespace

    private var headerScrimProgress: Double {
        min(1.0, max(0.0, Double((headerScrollOffset - 6.0) / 36.0)))
    }

    var body: some View {
        @Bindable var state = appState

        NavigationStack(path: $navPath) {
            ZStack(alignment: .top) {
                AmbientCanvasBackground()

                ScrollView {
                    VStack(spacing: 14) {
                        // 1. 主机连接与桌面程序在线态主卡 + 进行中对话快捷入口
                        hostStatusCard

                        // 2. Studio 三标签导航栏（总览 / 模型 / 配额）+ 筛选器（范围 / 项目 / 归档）
                        studioControlBar

                        // 3. 按当前选中标签呈现完整 Studio 看台内容
                        switch appState.studioTab {
                        case .overview:
                            studioOverviewSection
                        case .models:
                            studioModelsSection
                        case .quotas:
                            studioQuotasSection
                        }

                        // 底部为悬浮输入岛动态留足呼吸空间（随附件条增高自适应）
                        Spacer(minLength: max(136, composerHeight + 24))
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 64)
                    .padding(.bottom, 12)
                }
                .scrollEdgeEffectStyle(.soft, for: .all)
                .scrollBounceBehavior(.always)
                .scrollDismissesKeyboard(.interactively)
                .onScrollGeometryChange(for: CGFloat.self) { geo in
                    max(0, geo.contentOffset.y + geo.contentInsets.top)
                } action: { _, newValue in
                    headerScrollOffset = newValue
                }
                .refreshable {
                    await appState.connectActiveHost()
                }

                // 向下滚动时自动浮现顶部渐进毛玻璃遮罩，按安全区动态适配高度，避免小屏误遮首张卡片
                if headerScrimProgress > 0.005 {
                    GeometryReader { proxy in
                        ZStack {
                            Rectangle()
                                .fill(.ultraThinMaterial)
                            LinearGradient(
                                colors: [
                                    (colorScheme == .dark
                                        ? Color(red: 0.052, green: 0.052, blue: 0.058)
                                        : Color(red: 0.957, green: 0.965, blue: 0.980)).opacity(0.68),
                                    Color.clear
                                ],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        }
                        .mask(
                            LinearGradient(
                                stops: [
                                    .init(color: .black, location: 0.0),
                                    .init(color: .black.opacity(0.95), location: 0.56),
                                    .init(color: .black.opacity(0.45), location: 0.80),
                                    .init(color: .clear, location: 1.0)
                                ],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                        .frame(height: proxy.safeAreaInsets.top + 62)
                        .ignoresSafeArea(edges: .top)
                        .opacity(headerScrimProgress)
                    }
                    .allowsHitTesting(false)
                }

                // 顶部悬浮液态玻璃品牌栏
                WorkspaceGlassHeaderBar(
                    health: appState.activeConnectionHealth,
                    hostLabel: appState.activeHostDisplayName,
                    glassStyle: appState.preferences.glassMaterial,
                    isLoading: appState.isLoadingStudio || appState.directHealth == .connecting,
                    onTapConnection: {
                        showConnectionSwitcher = true
                    },
                    onTapReconnect: {
                        Task { await appState.connectActiveHost() }
                    }
                )

                // 底部常驻液态玻璃输入岛（内置轻量目标项目胶囊选择器）
                VStack {
                    Spacer()
                    MorphingComposerBar(
                        text: $quickPromptText,
                        attachments: $quickAttachments,
                        selectedModel: $quickModel,
                        selectedEffort: $quickEffort,
                        selectedOrchestratorPlanner: $quickOrchestratorPlanner,
                        placeholder: "输入信息",
                        isStreaming: isCreatingQuickChat,
                        glassStyle: appState.preferences.glassMaterial,
                        showContextButton: false,
                        availablePlanners: appState.availableOrchestratorPlanners,
                        projectOptions: appState.projects,
                        selectedProjectId: appState.selectedQuickProjectId,
                        onSelectProject: { projectId in
                            appState.selectedQuickProjectId = projectId
                        },
                        onSend: launchQuickConversation,
                        onStop: {}
                    )
                    .background(
                        GeometryReader { geo in
                            Color.clear.preference(key: WorkspaceComposerHeightPreferenceKey.self, value: geo.size.height)
                        }
                    )
                }
            }
            .onPreferenceChange(WorkspaceComposerHeightPreferenceKey.self) { height in
                if abs(height - composerHeight) > 2 {
                    composerHeight = height
                }
            }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: WorkspaceRoute.self) { route in
                switch route {
                case .runningConversations:
                    RunningConversationsView()
                case .conversation(let conv):
                    NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
                }
            }
            .navigationDestination(for: RemoteConversation.self) { conv in
                NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
            }
            .onAppear {
                guard !hasInitializedQuickModel else { return }
                hasInitializedQuickModel = true
                quickModel = appState.preferences.defaultModel
                quickOrchestratorPlanner = appState.preferences.defaultOrchestratorPlanner
                quickEffort = quickModel.clampedEffort(
                    appState.preferences.defaultEffort,
                    orchestratorPlanner: quickOrchestratorPlanner
                )
            }
            .onChange(of: appState.studioRange) { _, _ in
                selectedHeatCell = nil
            }
            .onChange(of: appState.studioWorkspace) { _, _ in
                selectedHeatCell = nil
            }
            .onChange(of: appState.studioIncludeArchived) { _, _ in
                selectedHeatCell = nil
            }
            .onChange(of: appState.studioTab) { _, _ in
                selectedHeatCell = nil
            }
            .sheet(isPresented: $showConnectionSwitcher) {
                ConnectionSwitcherSheet()
                    .presentationDetents([.medium, .large])
            }
        }
    }

    private func launchQuickConversation() {
        let prompt = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let pendingFiles = quickAttachments
        guard (!prompt.isEmpty || !pendingFiles.isEmpty), !isCreatingQuickChat else { return }
        let targetProjectId = appState.selectedQuickProjectId
        quickPromptText = ""
        quickAttachments = []
        isCreatingQuickChat = true
        Task {
            if let created = await appState.createConversation(
                title: nil,
                projectId: targetProjectId,
                model: quickModel,
                effort: quickEffort,
                orchestratorPlanner: quickOrchestratorPlanner,
                initialPrompt: prompt,
                initialAttachments: pendingFiles
            ) {
                navPath.append(WorkspaceRoute.conversation(created))
            } else {
                // 创建失败时恢复用户草稿与附件，防止心血丢失
                if quickPromptText.isEmpty {
                    quickPromptText = prompt
                }
                if quickAttachments.isEmpty {
                    quickAttachments = pendingFiles
                }
            }
            isCreatingQuickChat = false
        }
    }

    // MARK: - 1. 主机连接与桌面程序在线态主卡

    private var hostStatusCard: some View {
        let attentionCount = appState.attentionBadgeCount
        let decisionCount = appState.waitingDecisionCount
        let standbyCount = appState.standbyCount
        let runningCount = appState.studioOverview?.runningConversations
            ?? appState.conversations.filter { $0.runState.isActive }.count
        let agOnline = appState.isAntigravityOnline
        let iconAccent: Color = {
            if appState.directHealth.isConnected {
                return agOnline ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : LiquidGlassTheme.warningAmber
            }
            if case .offline = appState.directHealth {
                return LiquidGlassTheme.dangerRed
            }
            return .secondary
        }()
        let primaryStatusTitle: String = appState.directHealth.isConnected
            ? (agOnline ? "桌面端在线" : "桌面端未运行")
            : appState.directHealth.label

        return HStack(alignment: .center, spacing: 12) {
            Button {
                showConnectionSwitcher = true
            } label: {
                HStack(alignment: .center, spacing: 11) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(iconAccent.opacity(0.12))
                            .frame(width: 38, height: 38)
                        AgyGlyph(kind: .hostTerminal, size: 19, weight: 1.65)
                            .foregroundStyle(iconAccent)
                    }

                    VStack(alignment: .leading, spacing: 2.5) {
                        Text(primaryStatusTitle)
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(.primary)
                            .lineLimit(1)

                        if appState.directHealth.isConnected {
                            Text(
                                agOnline
                                    ? (appState.activeEndpointKind == "外网远程" ? "远程加密连接" : "局域网直连")
                                    : "桌面端待机中"
                            )
                            .font(.system(size: 12))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                        } else if case .offline = appState.directHealth {
                            Text("暂未连接电脑")
                                .font(.system(size: 12))
                                .foregroundStyle(LiquidGlassTheme.dangerText(for: colorScheme))
                                .lineLimit(1)
                        } else if appState.hosts.isEmpty {
                            Text("轻点添加并配对电脑")
                                .font(.system(size: 12))
                                .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                .lineLimit(1)
                        } else {
                            Text("正在连接电脑…")
                                .font(.system(size: 12))
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Spacer(minLength: 6)

            Button {
                navPath.append(WorkspaceRoute.runningConversations)
            } label: {
                if attentionCount > 0 {
                    StatusBadgePill(
                        text: decisionCount > 0 ? "\(attentionCount) 待处理" : "\(attentionCount) 未查看",
                        symbol: nil,
                        showPulseDot: decisionCount > 0,
                        tone: .info
                    )
                } else if runningCount > 0 {
                    StatusBadgePill(
                        text: standbyCount > 0 ? "\(runningCount) 运行 · \(standbyCount) 待命" : "\(runningCount) 进行中",
                        symbol: nil,
                        showPulseDot: true,
                        tone: .success
                    )
                } else if standbyCount > 0 {
                    StatusBadgePill(
                        text: "\(standbyCount) 待命中",
                        symbol: "clock.badge.checkmark",
                        showPulseDot: false,
                        tone: .warning
                    )
                } else {
                    StatusBadgePill(
                        text: "0 进行中",
                        symbol: "waveform",
                        showPulseDot: false,
                        tone: .neutral
                    )
                }
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(cardBorder, lineWidth: 0.7)
        )
    }

    // MARK: - 2. Studio 三标签与筛选器栏

    private var studioControlBar: some View {
        let overview = appState.studioOverview

        return VStack(alignment: .leading, spacing: 10) {
            // 三标签纯色胶囊分段切换
            HStack(spacing: 4) {
                ForEach(StudioTab.allCases) { tab in
                    let isSelected = appState.studioTab == tab
                    Button {
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.82)) {
                            appState.selectStudioTab(tab)
                        }
                    } label: {
                        Text(tab.title)
                            .font(.system(size: 13.5, weight: isSelected ? .semibold : .medium))
                            .foregroundStyle(isSelected ? .white : .primary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background {
                                if isSelected {
                                    Capsule()
                                        .fill(LiquidGlassTheme.adaptiveAccentFill(for: colorScheme))
                                        .matchedGeometryEffect(id: "studio-tab-active", in: studioTabNamespace)
                                }
                            }
                            .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(4)
            .background(cardSurface, in: Capsule())
            .overlay(Capsule().strokeBorder(cardBorder, lineWidth: 0.7))

            // 在总览 / 模型页显示时间范围、工作区和归档范围筛选器
            if appState.studioTab != .quotas {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        // 时间范围胶囊
                        HStack(spacing: 4) {
                            ForEach(StudioTimeRange.allCases) { range in
                                let active = appState.studioRange == range
                                Button {
                                    appState.setStudioRange(range)
                                } label: {
                                    Text(range.title)
                                        .font(.system(size: 12, weight: active ? .semibold : .medium))
                                        .foregroundStyle(active ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .secondary)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(
                                            active ? LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme) : Color.clear,
                                            in: Capsule()
                                        )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(3)
                        .background(cardSurface, in: Capsule())
                        .overlay(Capsule().strokeBorder(cardBorder, lineWidth: 0.6))

                        // 项目/工作区过滤菜单
                        if let workspaces = overview?.workspaces, !workspaces.isEmpty {
                            Menu {
                                Button {
                                    appState.setStudioWorkspace("all")
                                } label: {
                                    HStack {
                                        Text("全部项目")
                                        if appState.studioWorkspace == "all" {
                                            Image(systemName: "checkmark")
                                        }
                                    }
                                }

                                ForEach(workspaces) { ws in
                                    Button {
                                        appState.setStudioWorkspace(ws.id)
                                    } label: {
                                        HStack {
                                            Text("\(ws.isCurrent ? "● " : "")\(ws.id) (\(TokenNumberFormatter.chinese(ws.tokens)))")
                                            if appState.studioWorkspace == ws.id {
                                                Image(systemName: "checkmark")
                                            }
                                        }
                                    }
                                }
                            } label: {
                                HStack(spacing: 4.5) {
                                    AgyGlyph(kind: .workspaceFolder, size: 12.5, weight: 1.7)
                                    Text(appState.studioWorkspace == "all" ? "全部项目" : appState.studioWorkspace)
                                        .font(.system(size: 12, weight: .medium))
                                        .lineLimit(1)
                                    Image(systemName: "chevron.down")
                                        .font(.system(size: 9))
                                }
                                .foregroundStyle(appState.studioWorkspace == "all" ? .primary : LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                .padding(.horizontal, 10)
                                .padding(.vertical, 7)
                                .background(
                                    appState.studioWorkspace == "all" ? cardSurface : LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme),
                                    in: Capsule()
                                )
                                .overlay(Capsule().strokeBorder(cardBorder, lineWidth: 0.6))
                            }
                        }

                        // 归档开关（含归档 / 仅当前）
                        if (overview?.hasArchived ?? false) || !appState.studioIncludeArchived {
                            Button {
                                appState.toggleStudioIncludeArchived()
                            } label: {
                                HStack(spacing: 4) {
                                    Image(systemName: "arrow.left.arrow.right")
                                        .font(.system(size: 10.5))
                                    Text(appState.studioIncludeArchived ? "含归档" : "仅当前")
                                        .font(.system(size: 12, weight: .medium))
                                }
                                .foregroundStyle(appState.studioIncludeArchived ? .secondary : LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                .padding(.horizontal, 10)
                                .padding(.vertical, 7)
                                .background(
                                    appState.studioIncludeArchived ? cardSurface : LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme),
                                    in: Capsule()
                                )
                                .overlay(Capsule().strokeBorder(cardBorder, lineWidth: 0.6))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 1)
                }
            }
        }
    }

    // MARK: - Tab 1: 总览（配额速览 + 26 周热力图 + 趣味阅读对比 + 6 KPI）

    @ViewBuilder
    private var studioOverviewSection: some View {
        if let overview = appState.studioOverview {
            // 真实配额速览条
            if !overview.quotaGroups.isEmpty {
                quotaQuickStrip(overview.quotaGroups)
            }

            // 26 周活动热力图（紧随模型配额池之下）
            if !overview.heatCells.isEmpty {
                activityHeatmapCard(overview)
            }

            // 趣味阅读对比（65 本名著对比，紧随热力图下方）
            if let funBook = overview.funBook, !funBook.isEmpty {
                HStack(spacing: 10) {
                    Image(systemName: "books.vertical.fill")
                        .font(.system(size: 15))
                        .foregroundStyle(LiquidGlassTheme.brandCyan)
                    Text(funBook)
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(.primary)
                    Spacer()
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .background(cardSurface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
            }

            // 6 KPI 网格（复刻 home-studio-panel.js）
            studioKpiGrid(overview)
        } else {
            emptyStudioPlaceholder
        }
    }

    private func quotaQuickStrip(_ groups: [StudioQuotaGroup]) -> some View {
        Button {
            withAnimation(.spring(response: 0.28, dampingFraction: 0.82)) {
                appState.selectStudioTab(.quotas)
            }
        } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Label("模型配额池", systemImage: "gauge.with.dots.needle.33percent")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(.primary)
                    Spacer()
                    Text("查看详情")
                        .font(.caption)
                        .foregroundStyle(LiquidGlassTheme.brandBlue)
                    Image(systemName: "chevron.right")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(LiquidGlassTheme.brandBlue)
                }

                HStack(spacing: 12) {
                    ForEach(groups.prefix(2)) { grp in
                        let rem5h = grp.fiveHour?.remaining
                        let remWk = grp.weekly?.remaining
                        VStack(alignment: .leading, spacing: 5) {
                            HStack {
                                Text(grp.name)
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)
                                Spacer()
                                if appState.preferences.showQuotaPaceBadges {
                                    paceBadge(status: grp.paceStatus, label: grp.paceLabel)
                                }
                            }
                            HStack(spacing: 8) {
                                if let rem5h {
                                    miniQuotaBar(label: "5h", remaining: rem5h)
                                }
                                if let remWk {
                                    miniQuotaBar(label: "周", remaining: remWk)
                                }
                            }
                        }
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.primary.opacity(0.04), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
            }
            .padding(14)
            .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
        }
        .buttonStyle(.plain)
    }

    private func miniQuotaBar(label: String, remaining: Double) -> some View {
        let clamped = max(0, min(1, remaining))
        let pct = Int((clamped * 100).rounded())
        return VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 2) {
                Text(label)
                    .font(.system(size: 10))
                    .foregroundStyle(.secondary)
                Spacer()
                Text("\(pct)%")
                    .font(.system(size: 10.5, weight: .semibold).monospacedDigit())
                    .foregroundStyle(quotaColor(remaining: clamped))
            }
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(Color.primary.opacity(0.09))
                    Capsule()
                        .fill(quotaColor(remaining: clamped))
                        .frame(width: max(4, geo.size.width * clamped))
                }
            }
            .frame(height: 5)
        }
    }

    private func studioKpiGrid(_ overview: StudioOverview) -> some View {
        let sessionSub: String = {
            var parts: [String] = []
            if overview.subagentSessions > 0 {
                parts.append("+\(overview.subagentSessions) 子代理")
            }
            if overview.archivedSessions > 0 {
                parts.append("当前 \(overview.activeSessions) · 归档 \(overview.archivedSessions)")
            }
            return parts.joined(separator: " · ")
        }()

        let tokenSub: String = {
            if overview.totalTokens > 0 && overview.subagentTokens > 0 {
                let subPct = Int((Double(overview.subagentTokens) / Double(overview.totalTokens) * 100.0).rounded())
                return "主代理 \(100 - subPct)% · 蜂群 \(subPct)%"
            }
            return "仅本地统计"
        }()

        let favModel = overview.favoriteModel ?? "—"
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let successIcon = LiquidGlassTheme.successText(for: colorScheme)

        return LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
            kpiCard(
                title: "会话数",
                icon: "bubble.left.and.bubble.right",
                iconColor: accent,
                value: overview.sessions.formatted(.number),
                subtitle: sessionSub.isEmpty ? "已统计主会话" : sessionSub
            )

            kpiCard(
                title: "模型调用",
                icon: "arrow.triangle.2.circlepath",
                iconColor: .secondary,
                value: overview.calls.formatted(.number),
                subtitle: "均 \(String(format: "%.1f", overview.avgTurnsPerConversation)) 次 / 会话"
            )

            kpiCard(
                title: "Token 总量",
                icon: "sum",
                iconColor: accent,
                value: TokenNumberFormatter.chinese(overview.totalTokens),
                subtitle: tokenSub
            )

            kpiCard(
                title: "活跃天数",
                icon: "calendar",
                iconColor: .secondary,
                value: "\(overview.activeDays) 天",
                subtitle: "近 24 小时 \(TokenNumberFormatter.chinese(overview.last24hTokens))"
            )

            kpiCard(
                title: "缓存命中率",
                icon: "bolt.shield",
                iconColor: successIcon,
                value: overview.totalInput > 0 ? String(format: "%.1f%%", overview.cacheHitRate) : "—",
                subtitle: overview.peakHour.map { "高频 \($0)" } ?? "含提示词缓存"
            )

            kpiCard(
                title: "最常用模型",
                icon: "cpu",
                iconColor: .secondary,
                value: favModel,
                subtitle: "主用模型 · 按用量排序",
                isCompactValue: true
            )
        }
    }

    private func kpiCard(
        title: String,
        icon: String,
        iconColor: Color,
        value: String,
        subtitle: String,
        isCompactValue: Bool = false
    ) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 5) {
                Image(systemName: icon)
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(iconColor)
                Text(title)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(.secondary)
                Spacer()
            }
            Text(value)
                .font(isCompactValue
                    ? .system(size: 17, weight: .bold)
                    : .system(size: 20, weight: .bold, design: .rounded).monospacedDigit())
                .foregroundStyle(.primary)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
                .frame(height: 24, alignment: .leading)
            Text(subtitle)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .padding(13)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
    }

    private func activityHeatmapCard(_ overview: StudioOverview) -> some View {
        // 将一维日期数组按每周 7 天（周日→周六）分列
        let cells = overview.heatCells
        let columns: [[StudioHeatCell]] = stride(from: 0, to: cells.count, by: 7).map {
            Array(cells[$0..<min($0 + 7, cells.count)])
        }

        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("近 26 周活动热力图", systemImage: "square.grid.3x3.fill")
                    .font(.system(size: 14, weight: .semibold))
                Spacer()
                if let cell = selectedHeatCell {
                    Text("\(StudioETAFormatter.shortMonthDay(from: cell.date)) · \(TokenNumberFormatter.chinese(cell.tokens))")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                } else {
                    HStack(spacing: 3) {
                        Text("少").font(.system(size: 10)).foregroundStyle(.tertiary)
                        ForEach(0...5, id: \.self) { lv in
                            RoundedRectangle(cornerRadius: 2)
                                .fill(heatColor(level: lv))
                                .frame(width: 8, height: 8)
                        }
                        Text("多").font(.system(size: 10)).foregroundStyle(.tertiary)
                    }
                }
            }

            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .top, spacing: 3) {
                        ForEach(Array(columns.enumerated()), id: \.offset) { colIdx, colCells in
                            VStack(spacing: 3) {
                                ForEach(colCells) { cell in
                                    let isChosen = selectedHeatCell?.date == cell.date
                                    RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                                        .fill(heatColor(level: cell.level))
                                        .frame(width: 11, height: 11)
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 2.5)
                                                .strokeBorder(isChosen ? Color.primary : Color.clear, lineWidth: 1)
                                        )
                                        .onTapGesture {
                                            UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                            selectedHeatCell = (selectedHeatCell?.date == cell.date) ? nil : cell
                                        }
                                }
                            }
                            .id(colIdx)
                        }
                    }
                    .padding(.vertical, 2)
                }
                .onAppear {
                    if let last = columns.indices.last {
                        proxy.scrollTo(last, anchor: .trailing)
                    }
                }
            }
        }
        .padding(14)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
    }

    private func heatColor(level: Int) -> Color {
        switch level {
        case 0: return colorScheme == .dark ? Color.white.opacity(0.06) : Color.black.opacity(0.05)
        case 1: return LiquidGlassTheme.brandBlue.opacity(0.22)
        case 2: return LiquidGlassTheme.brandBlue.opacity(0.40)
        case 3: return LiquidGlassTheme.brandBlue.opacity(0.58)
        case 4: return LiquidGlassTheme.brandBlue.opacity(0.78)
        default: return LiquidGlassTheme.brandBlue
        }
    }

    // MARK: - Tab 2: 模型（每日分模型堆叠柱状图 + 模型明细列表）

    @ViewBuilder
    private var studioModelsSection: some View {
        if let overview = appState.studioOverview {
            let colorByModel = StudioColorPalette.colorMap(for: overview.models)

            if !overview.modelDays.isEmpty {
                dailyModelStackedChart(overview, colorByModel: colorByModel)
            }

            if overview.models.isEmpty {
                ContentUnavailableView("暂无模型用量数据", systemImage: "cpu", description: Text("尝试切换时间范围或开启「含归档」查看历史会话。"))
                    .padding(.vertical, 24)
            } else {
                modelBreakdownCard(overview.models, colorByModel: colorByModel)
            }
        } else {
            emptyStudioPlaceholder
        }
    }

    private func dailyModelStackedChart(_ overview: StudioOverview, colorByModel: [String: Color]) -> some View {
        struct ChartBarSegment: Identifiable {
            let id: String
            let dateLabel: String
            let model: String
            let tokens: Int
        }

        let orderedDays = overview.modelDays.sorted { $0.date < $1.date }
        var xDomain: [String] = []
        var seenLabels: Set<String> = []
        for day in orderedDays {
            if seenLabels.insert(day.label).inserted {
                xDomain.append(day.label)
            }
        }

        var segments: [ChartBarSegment] = []
        for day in orderedDays {
            let sortedMods = day.models.sorted { $0.value > $1.value }
            for (mId, tok) in sortedMods where tok > 0 {
                segments.append(ChartBarSegment(id: "\(day.date)-\(mId)", dateLabel: day.label, model: mId, tokens: tok))
            }
        }

        let topDay = orderedDays.max(by: { $0.totalTokens < $1.totalTokens })

        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label(appState.studioRange == .days7 ? "近 7 天分模型趋势" : "近 30 天分模型趋势", systemImage: "chart.bar.xaxis")
                    .font(.system(size: 14.5, weight: .semibold))
                Spacer()
                if let topDay, topDay.totalTokens > 0 {
                    Text("峰值 \(topDay.label) · \(TokenNumberFormatter.chinese(topDay.totalTokens))")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            Chart {
                ForEach(segments) { seg in
                    BarMark(
                        x: .value("日期", seg.dateLabel),
                        y: .value("Token", seg.tokens)
                    )
                    .foregroundStyle(colorByModel[seg.model] ?? StudioColorPalette.color(for: seg.model))
                }

                ForEach(orderedDays) { day in
                    LineMark(
                        x: .value("日期", day.label),
                        y: .value("总量", day.totalTokens)
                    )
                    .interpolationMethod(.catmullRom)
                    .lineStyle(StrokeStyle(lineWidth: 2))
                    .foregroundStyle(LiquidGlassTheme.brandBlue.opacity(0.85))
                }
            }
            .chartXScale(domain: xDomain)
            .chartYAxis {
                AxisMarks(position: .leading) { val in
                    AxisGridLine().foregroundStyle(Color.primary.opacity(0.06))
                    if let intVal = val.as(Int.self) {
                        AxisValueLabel(TokenNumberFormatter.axisLabel(intVal))
                            .font(.caption2)
                    }
                }
            }
            .chartXAxis {
                AxisMarks(values: .automatic(desiredCount: 6)) { _ in
                    AxisValueLabel().font(.caption2)
                }
            }
            .frame(height: 185)
        }
        .padding(14)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
    }

    private func modelBreakdownCard(_ models: [StudioModelUsageItem], colorByModel: [String: Color]) -> some View {
        let cap = 6
        let shown = modelsExpanded ? models : Array(models.prefix(cap))

        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("模型用量分布", systemImage: "square.stack.3d.up")
                    .font(.system(size: 14.5, weight: .semibold))
                Spacer()
                Text("共 \(models.count) 个模型")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            ForEach(Array(shown.enumerated()), id: \.element.id) { idx, item in
                let swatch = colorByModel[item.id] ?? StudioColorPalette.color(for: item.id, camp: item.camp)
                let sharePct = String(format: "%.1f%%", item.share * 100.0)
                let cacheText = item.cacheHitRate.map { " · \(Int(($0 * 100).rounded()))% 缓存" } ?? ""

                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 8) {
                        RoundedRectangle(cornerRadius: 3)
                            .fill(swatch)
                            .frame(width: 10, height: 10)

                        Text(item.id)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(.primary)
                            .lineLimit(1)

                        if let subPct = item.subagentPercent {
                            Text("蜂群 \(subPct)%")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(LiquidGlassTheme.brandCyan)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(LiquidGlassTheme.brandCyan.opacity(0.12), in: Capsule())
                        }

                        Spacer()

                        Text(sharePct)
                            .font(.system(size: 13.5, weight: .bold).monospacedDigit())
                            .foregroundStyle(.primary)
                    }

                    HStack {
                        Text("\(TokenNumberFormatter.chinese(item.totalInputTokens)) 入 · \(TokenNumberFormatter.chinese(item.output)) 出\(cacheText)")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Spacer()
                        Text("\(item.sessions) 会话")
                            .font(.caption2)
                            .foregroundStyle(.tertiary)
                    }

                    GeometryReader { geo in
                        ZStack(alignment: .leading) {
                            Capsule().fill(Color.primary.opacity(0.06))
                            Capsule()
                                .fill(swatch)
                                .frame(width: max(6, geo.size.width * item.share))
                        }
                    }
                    .frame(height: 5)
                }

                if idx < shown.count - 1 {
                    Divider().opacity(0.35)
                }
            }

            if models.count > cap {
                Button {
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.84)) {
                        modelsExpanded.toggle()
                    }
                } label: {
                    Text(modelsExpanded ? "收起" : "展开其余 \(models.count - cap) 个模型")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(LiquidGlassTheme.brandBlue)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(14)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
    }

    // MARK: - Tab 3: 配额（真实模型配额池 5h + Weekly + 本地实时倒计时 ETA）

    private var studioQuotasSection: some View {
        let groups = appState.studioOverview?.quotaGroups ?? []

        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("模型配额池剩余", systemImage: "chart.pie")
                    .font(.system(size: 15, weight: .semibold))
                Spacer()

                Button {
                    Task { await appState.refreshStudioQuotasManually() }
                } label: {
                    HStack(spacing: 4) {
                        if appState.isRefreshingQuotas {
                            ProgressView().controlSize(.mini)
                        } else {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 11.5, weight: .semibold))
                        }
                        Text(appState.isRefreshingQuotas ? "刷新中" : "刷新配额")
                            .font(.system(size: 12, weight: .semibold))
                    }
                    .foregroundStyle(.primary)
                    .padding(.horizontal, 11)
                    .padding(.vertical, 6)
                }
                .buttonStyle(.plain)
                .disabled(appState.isRefreshingQuotas)
                .background(cardSurface, in: Capsule())
                .overlay(Capsule().strokeBorder(cardBorder, lineWidth: 0.6))
            }

            if groups.isEmpty {
                VStack(spacing: 10) {
                    Image(systemName: appState.isAntigravityOnline ? "hourglass" : "desktopcomputer.trianglebadge.exclamationmark")
                        .font(.system(size: 28, weight: .light))
                        .foregroundStyle(.secondary)
                    Text(appState.isAntigravityOnline ? "正在同步实时模型配额池…" : "Antigravity 桌面端未在线")
                        .font(.subheadline.weight(.medium))
                    Text("在电脑上打开 Antigravity 后，此处将自动显示 Gemini 与 Claude / GPT 的 5 小时及周额度剩余比例。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 28)
                .padding(.horizontal, 18)
                .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
            } else {
                TimelineView(.periodic(from: .now, by: 30)) { context in
                    VStack(spacing: 12) {
                        ForEach(groups) { grp in
                            quotaPoolCard(grp, now: context.date)
                        }
                    }
                }
            }
        }
    }

    private func quotaPoolCard(_ grp: StudioQuotaGroup, now: Date) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(grp.name)
                    .font(.system(size: 15.5, weight: .semibold))
                Spacer()
                if appState.preferences.showQuotaPaceBadges {
                    paceBadge(status: grp.paceStatus, label: grp.paceLabel)
                }
            }

            if let five = grp.fiveHour, five.available, !five.disabled, let rem = five.remaining {
                quotaWindowRow(title: "5 小时窗口 (5h)", remaining: rem, resetAt: five.resetAt, now: now)
            }

            if let wk = grp.weekly, wk.available, !wk.disabled, let rem = wk.remaining {
                quotaWindowRow(title: "每周额度 (Weekly)", remaining: rem, resetAt: wk.resetAt, now: now)
            }

            if let detail = grp.paceDetail, !detail.isEmpty {
                Text(detail)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(15)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
    }

    private func quotaWindowRow(title: String, remaining: Double, resetAt: String?, now: Date) -> some View {
        let clamped = max(0, min(1, remaining))
        let pct = Int((clamped * 100).rounded())
        let eta = StudioETAFormatter.resetCountdown(from: resetAt, now: now)
        let tint = quotaColor(remaining: clamped)

        return VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(title)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(.secondary)
                Spacer()
                Text("\(pct)% · \(eta)")
                    .font(.system(size: 13, weight: .semibold).monospacedDigit())
                    .foregroundStyle(tint)
            }

            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(Color.primary.opacity(0.08))
                    Capsule()
                        .fill(tint)
                        .frame(width: max(6, geo.size.width * clamped))
                }
            }
            .frame(height: 8)
        }
    }

    // MARK: - Helpers

    private func paceBadge(status: String, label: String) -> some View {
        let color: Color = {
            switch status {
            case "low", "exhaust": return LiquidGlassTheme.dangerRed
            case "tight": return LiquidGlassTheme.warningAmber
            case "ok": return LiquidGlassTheme.onlineGreen
            default: return .secondary
            }
        }()
        return Text(label)
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(color)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(color.opacity(0.13), in: Capsule())
    }

    private func quotaColor(remaining: Double) -> Color {
        if remaining <= 0.15 { return LiquidGlassTheme.dangerRed }
        if remaining <= 0.35 { return LiquidGlassTheme.warningAmber }
        return LiquidGlassTheme.brandBlue
    }

    private var emptyStudioPlaceholder: some View {
        VStack(spacing: 12) {
            if appState.isLoadingStudio {
                ProgressView("正在加载 Studio 数据看台…")
            } else {
                Image(systemName: "chart.xyaxis.line")
                    .font(.system(size: 32, weight: .light))
                    .foregroundStyle(.secondary)
                Text("暂无看台统计数据")
                    .font(.subheadline.weight(.medium))
                Text("连接运行中的电脑主机后将自动同步全部会话用量与配额信息。")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 36)
        .padding(.horizontal, 20)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
    }

    private var cardSurface: Color {
        LiquidGlassTheme.cardSurface(for: colorScheme)
    }

    private var cardBorder: Color {
        LiquidGlassTheme.cardBorder(for: colorScheme)
    }
}

// MARK: - 顶部主机快速切换与管理弹窗

private struct ConnectionSwitcherSheet: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss

    private enum HostActionSheet: Identifiable {
        case add
        case edit(HostProfile)

        var id: String {
            switch self {
            case .add: return "add"
            case .edit(let h): return "edit-\(h.id.uuidString)"
            }
        }
    }

    @State private var hostSheet: HostActionSheet?

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                List {
                    Section("已配对设备") {
                        if appState.hosts.isEmpty {
                            Text("尚未配对任何电脑主机")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(appState.hosts) { host in
                                let isCurrent = appState.selectedHost?.id == host.id
                                Button {
                                    appState.selectHost(host)
                                    dismiss()
                                } label: {
                                    HStack(spacing: 10) {
                                        Image(systemName: isCurrent ? "checkmark.circle.fill" : "laptopcomputer")
                                            .foregroundStyle(isCurrent ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .secondary)

                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(host.name)
                                                .font(.body.weight(.medium))
                                                .foregroundStyle(.primary)
                                            Text(host.baseURLString.isEmpty ? (host.remoteURLString ?? "") : host.baseURLString)
                                                .font(.caption)
                                                .foregroundStyle(.secondary)
                                                .lineLimit(1)
                                        }

                                        Spacer()

                                        if isCurrent {
                                            Text(appState.directHealth.label)
                                                .font(.caption.weight(.medium))
                                                .foregroundStyle(LiquidGlassTheme.statusTextColor(for: appState.directHealth, colorScheme: colorScheme))
                                        }
                                    }
                                }
                                .swipeActions(edge: .trailing) {
                                    Button("编辑") {
                                        hostSheet = .edit(host)
                                    }
                                    .tint(LiquidGlassTheme.brandBlue)
                                }
                            }
                        }

                        Button {
                            hostSheet = .add
                        } label: {
                            Label("新建设备", systemImage: "plus.circle.fill")
                                .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                        }
                    }

                    Section("运行状态") {
                        LabeledContent("连接方式", value: appState.activeEndpointKind == "外网远程" ? "远程加密连接" : "局域网直连")
                        LabeledContent("桌面端状态", value: appState.isAntigravityOnline ? "在线" : "待机中")
                        Button {
                            dismiss()
                            appState.selectedTab = .settings
                        } label: {
                            Label("前往设置管理全部主机", systemImage: "gearshape")
                        }
                    }
                }
                .scrollContentBackground(.hidden)
            }
            .navigationTitle("连接状态")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                }
            }
            .sheet(item: $hostSheet) { sheet in
                switch sheet {
                case .add:
                    AddHostPairingSheet()
                case .edit(let host):
                    HostEditorSheet(existingHost: host)
                }
            }
        }
    }
}
