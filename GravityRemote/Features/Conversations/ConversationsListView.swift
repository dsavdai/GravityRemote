import SwiftUI

enum ConversationFilterTab: String, CaseIterable, Identifiable {
    case active = "全部"
    case running = "进行中"
    case pinned = "置顶"
    case starred = "星标"
    case archived = "归档"

    var id: String { rawValue }

    var symbolName: String {
        switch self {
        case .active: return "tray.full"
        case .running: return "circle.dotted.and.circle"
        case .pinned: return "pin"
        case .starred: return "star"
        case .archived: return "archivebox"
        }
    }
}

private enum ThreadListViewMode: String {
    case workspaces // Codex / Antigravity 桌面端默认：项目工作区树 + 全局线程
    case timeline   // 按时间流：进行中 / 置顶 / 今天 / 昨天 / 近 7 天 / 更早
}

private enum ConversationProjectScope: Hashable {
    case all
    case global
    case project(String)
}

private enum WorkspaceNavTarget: Hashable {
    case conversation(RemoteConversation)
    case projectDetail(ProjectSummary)
}

private enum ActiveThreadSheet: Identifiable {
    case newConversation(projectId: String?)
    case createProject
    case editProject(ProjectSummary)
    case browseFiles(ProjectSummary)

    var id: String {
        switch self {
        case .newConversation(let pid): return "newconv-\(pid ?? "global")"
        case .createProject: return "createproj"
        case .editProject(let p): return "editproj-\(p.id)"
        case .browseFiles(let p): return "files-\(p.id)"
        }
    }
}

/// Codex × Antigravity 桌面端一体化「项目工作区 × 会话线程」融合主视图：
/// - 彻底消除「项目」与「会话」两张皮的 Tab 割裂，与桌面端工作区模型 1:1 对齐
/// - 默认按项目折叠工作区呈现（进行中置顶 → 各项目工作区与线程树 → 全局工作区），支持一键瞬切时间流视图
/// - 全套采用 Antigravity 专属精密几何矢量图标，保留项目建改删、代码文件浏览、会话置顶/星标/归档全部能力
struct ConversationsListView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme

    @State private var navPath = NavigationPath()
    @State private var viewMode: ThreadListViewMode = .workspaces
    @State private var searchText = ""
    @State private var isSearchVisible = false
    @FocusState private var isSearchFocused: Bool
    @State private var filter: ConversationFilterTab = .active
    @State private var projectScope: ConversationProjectScope = .all

    @State private var expandedProjectIds: Set<String> = []
    @State private var isGlobalExpanded: Bool = true
    @State private var hasInitializedExpanded = false

    @State private var activeSheet: ActiveThreadSheet?
    @State private var renamingConversation: RemoteConversation?
    @State private var renameDraft = ""
    @State private var pendingDeleteConversation: RemoteConversation?
    @State private var pendingDeleteProject: ProjectSummary?

    private var cardSurface: Color {
        LiquidGlassTheme.cardSurface(for: colorScheme)
    }

    private var cardBorder: Color {
        LiquidGlassTheme.cardBorder(for: colorScheme)
    }

    private var hasActiveFilter: Bool {
        filter != .active || projectScope != .all
    }

    private var scopeButtonTitle: String {
        var parts: [String] = []
        if filter != .active {
            parts.append(filter.rawValue)
        }
        switch projectScope {
        case .all:
            break
        case .global:
            parts.append("全局")
        case .project(let pid):
            if let name = appState.projects.first(where: { $0.id == pid })?.name {
                parts.append(name)
            }
        }
        return parts.isEmpty ? "全部" : parts.joined(separator: " · ")
    }

    private var sortedRealProjects: [ProjectSummary] {
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let list = appState.nonGlobalProjects.filter { !$0.archived }
        let filtered: [ProjectSummary]
        if query.isEmpty {
            filtered = list
        } else {
            filtered = list.filter { proj in
                let nameMatch = proj.name.localizedCaseInsensitiveContains(query)
                    || (proj.primaryDisplayPath?.localizedCaseInsensitiveContains(query) ?? false)
                    || (proj.primaryGitBranch?.localizedCaseInsensitiveContains(query) ?? false)
                let hasConvMatch = conversationsForProject(proj.id).contains { matchesSearch($0, query: query) }
                return nameMatch || hasConvMatch
            }
        }
        return filtered.sorted { lhs, rhs in
            let lRun = runningCountForProject(lhs)
            let rRun = runningCountForProject(rhs)
            if lRun != rRun { return lRun > rRun }
            let lDate = latestActivityDate(for: lhs)
            let rDate = latestActivityDate(for: rhs)
            if lDate != rDate { return lDate > rDate }
            return lhs.name.localizedStandardCompare(rhs.name) == .orderedAscending
        }
    }

    private var filteredConversations: [RemoteConversation] {
        let base = appState.conversations.filter { conv in
            let matchesTab: Bool
            switch filter {
            case .active: matchesTab = !conv.isArchived
            case .running: matchesTab = conv.isLiveOrStandby && !conv.isArchived
            case .pinned: matchesTab = conv.isPinned && !conv.isArchived
            case .starred: matchesTab = conv.isStarred && !conv.isArchived
            case .archived: matchesTab = conv.isArchived
            }
            guard matchesTab else { return false }

            switch projectScope {
            case .all:
                return true
            case .global:
                return appState.isGlobalConversation(conv)
            case .project(let pid):
                return conv.metadata?.projectId == pid
            }
        }
        let sorted = sortConversations(base)
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else { return sorted }
        return sorted.filter { matchesSearch($0, query: query) }
    }

    private var attentionSpotlightConversations: [RemoteConversation] {
        guard filter == .active, projectScope == .all else { return [] }
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let list = appState.attentionConversations
        if query.isEmpty { return list }
        return list.filter { matchesSearch($0, query: query) }
    }

    private var runningSpotlightConversations: [RemoteConversation] {
        guard filter == .active, projectScope == .all else { return [] }
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let attentionIds = Set(attentionSpotlightConversations.map(\.id))
        let list = appState.conversations.filter { conv in
            !conv.isArchived && conv.isLiveOrStandby && !attentionIds.contains(conv.id)
        }
        let sorted = sortConversations(list)
        if query.isEmpty { return sorted }
        return sorted.filter { matchesSearch($0, query: query) }
    }

    private var globalActiveConversations: [RemoteConversation] {
        let base = appState.conversations.filter { appState.isGlobalConversation($0) && !$0.isArchived }
        let sorted = sortConversations(base)
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else { return sorted }
        return sorted.filter { matchesSearch($0, query: query) }
    }

    /// 是否呈现一体化项目工作区树（默认视图 + 未限定单一状态/单一项目）
    private var showsWorkspaceTree: Bool {
        viewMode == .workspaces && filter == .active && projectScope == .all
    }

    private struct TimelineSectionBucket: Identifiable {
        let id: String
        let title: String
        let isRunningHighlight: Bool
        let items: [RemoteConversation]
    }

    private var timelineSections: [TimelineSectionBucket] {
        let items = filteredConversations
        guard !items.isEmpty else { return [] }

        let cal = Calendar.current
        let now = Date()
        let sevenDaysAgo = cal.date(byAdding: .day, value: -7, to: now) ?? now

        var attentionList: [RemoteConversation] = []
        var runningList: [RemoteConversation] = []
        var pinnedList: [RemoteConversation] = []
        var todayList: [RemoteConversation] = []
        var yesterdayList: [RemoteConversation] = []
        var weekList: [RemoteConversation] = []
        var earlierList: [RemoteConversation] = []

        for conv in items {
            if appState.isConversationNeedingAttention(conv) && filter == .active {
                attentionList.append(conv)
            } else if conv.isLiveOrStandby && filter != .running {
                runningList.append(conv)
            } else if conv.isPinned && filter == .active {
                pinnedList.append(conv)
            } else if let date = conv.updatedDate {
                if cal.isDateInToday(date) {
                    todayList.append(conv)
                } else if cal.isDateInYesterday(date) {
                    yesterdayList.append(conv)
                } else if date >= sevenDaysAgo {
                    weekList.append(conv)
                } else {
                    earlierList.append(conv)
                }
            } else {
                earlierList.append(conv)
            }
        }

        var result: [TimelineSectionBucket] = []
        if !attentionList.isEmpty {
            let orderedAttention = attentionList.sorted { lhs, rhs in
                if lhs.needsDecision != rhs.needsDecision { return lhs.needsDecision }
                return (lhs.updatedDate ?? .distantPast) > (rhs.updatedDate ?? .distantPast)
            }
            result.append(TimelineSectionBucket(id: "sec-attention", title: "待处理提醒", isRunningHighlight: false, items: orderedAttention))
        }
        if !runningList.isEmpty {
            result.append(TimelineSectionBucket(id: "sec-running", title: "进行中与待命", isRunningHighlight: true, items: runningList))
        }
        if !pinnedList.isEmpty {
            result.append(TimelineSectionBucket(id: "sec-pinned", title: "置顶", isRunningHighlight: false, items: pinnedList))
        }
        if !todayList.isEmpty {
            result.append(TimelineSectionBucket(id: "sec-today", title: "今天", isRunningHighlight: false, items: todayList))
        }
        if !yesterdayList.isEmpty {
            result.append(TimelineSectionBucket(id: "sec-yesterday", title: "昨天", isRunningHighlight: false, items: yesterdayList))
        }
        if !weekList.isEmpty {
            result.append(TimelineSectionBucket(id: "sec-week", title: "近 7 天", isRunningHighlight: false, items: weekList))
        }
        if !earlierList.isEmpty {
            result.append(TimelineSectionBucket(id: "sec-earlier", title: "更早", isRunningHighlight: false, items: earlierList))
        }
        return result
    }

    private var initialNewProjectId: String? {
        if case .project(let pid) = projectScope {
            return pid
        }
        return nil
    }

    var body: some View {
        NavigationStack(path: $navPath) {
            ZStack {
                AmbientCanvasBackground()

                VStack(spacing: 0) {
                    if isSearchVisible {
                        compactSearchBar
                            .transition(.move(edge: .top).combined(with: .opacity))
                    }

                    contentArea
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .navigationDestination(for: WorkspaceNavTarget.self) { target in
                switch target {
                case .conversation(let conv):
                    NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
                case .projectDetail(let proj):
                    ProjectDetailView(project: proj)
                }
            }
            .navigationDestination(for: RemoteConversation.self) { conv in
                NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
            }
            .toolbar {
                // 左侧：无底板纯文字主标 + 独立筛选菜单（零双层套壳）
                ToolbarItem(placement: .topBarLeading) {
                    Text("会话")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundStyle(.primary)
                }
                .sharedBackgroundVisibility(.hidden)

                ToolbarItem(placement: .topBarLeading) {
                    filterMenuPill
                }

                // 右侧：原创几何矢量图标组（搜索 + 工作区树/时间流切换 + 新建对话）
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        withAnimation(.snappy(duration: 0.22)) {
                            if isSearchVisible {
                                searchText = ""
                                isSearchFocused = false
                                isSearchVisible = false
                            } else {
                                isSearchVisible = true
                                DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) {
                                    isSearchFocused = true
                                }
                            }
                        }
                    } label: {
                        AgyGlyph(kind: isSearchVisible ? .close : .search, size: 21, weight: 1.85)
                            .foregroundStyle(isSearchVisible ? .secondary : .primary)
                    }
                    .tint(.primary)
                    .accessibilityLabel(isSearchVisible ? "关闭搜索" : "搜索项目与会话")

                    Button {
                        UIImpactFeedbackGenerator(style: .light).impactOccurred()
                        withAnimation(.snappy(duration: 0.22)) {
                            viewMode = (viewMode == .workspaces) ? .timeline : .workspaces
                        }
                    } label: {
                        AgyGlyph(
                            kind: viewMode == .workspaces ? .viewTree : .viewTimeline,
                            size: 21,
                            weight: 1.85
                        )
                        .foregroundStyle(viewMode == .timeline ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .primary)
                    }
                    .tint(viewMode == .timeline ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .primary)
                    .accessibilityLabel(viewMode == .workspaces ? "切换为按时间流查看" : "切换为按项目工作区查看")

                    Button {
                        activeSheet = .newConversation(projectId: initialNewProjectId)
                    } label: {
                        AgyGlyph(kind: .compose, size: 21, weight: 1.85)
                            .foregroundStyle(.primary)
                    }
                    .tint(.primary)
                    .disabled(appState.selectedHost == nil)
                    .accessibilityLabel("新建会话")
                }
            }
            .sheet(item: $activeSheet) { sheet in
                switch sheet {
                case .newConversation(let pid):
                    NewConversationSheet(initialProjectId: pid) { created in
                        navPath.append(WorkspaceNavTarget.conversation(created))
                    }
                case .createProject:
                    ProjectEditorSheet(existing: nil)
                case .editProject(let proj):
                    ProjectEditorSheet(existing: proj)
                case .browseFiles(let proj):
                    ProjectFileBrowserSheet(project: proj)
                }
            }
            .alert("重命名会话", isPresented: Binding(
                get: { renamingConversation != nil },
                set: { if !$0 { renamingConversation = nil } }
            )) {
                TextField("会话标题", text: $renameDraft)
                Button("取消", role: .cancel) { renamingConversation = nil }
                Button("保存") {
                    if let target = renamingConversation {
                        let title = renameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                        if !title.isEmpty {
                            Task {
                                await appState.updateConversationAnnotations(conversationId: target.id, title: title)
                            }
                        }
                    }
                    renamingConversation = nil
                }
            }
            .confirmationDialog(
                "确认永久删除该会话？",
                isPresented: Binding(
                    get: { pendingDeleteConversation != nil },
                    set: { if !$0 { pendingDeleteConversation = nil } }
                ),
                titleVisibility: .visible
            ) {
                Button("永久删除", role: .destructive) {
                    if let target = pendingDeleteConversation {
                        Task { await appState.deleteConversation(target.id) }
                    }
                    pendingDeleteConversation = nil
                }
                Button("取消", role: .cancel) { pendingDeleteConversation = nil }
            } message: {
                Text("删除后该会话与记录将从主机永久移除，无法撤销。")
            }
            .confirmationDialog(
                "移除项目「\(pendingDeleteProject?.name ?? "")」？",
                isPresented: Binding(
                    get: { pendingDeleteProject != nil },
                    set: { if !$0 { pendingDeleteProject = nil } }
                ),
                titleVisibility: .visible
            ) {
                Button("仅移除项目绑定", role: .destructive) {
                    if let target = pendingDeleteProject {
                        Task {
                            do {
                                try await appState.deleteProject(projectId: target.id)
                                appState.showBanner("已移除项目「\(target.name)」")
                            } catch {
                                appState.showBanner("移除项目失败：\(error.localizedDescription)")
                            }
                        }
                    }
                    pendingDeleteProject = nil
                }
                Button("取消", role: .cancel) { pendingDeleteProject = nil }
            } message: {
                Text("仅移除项目与目录绑定关系，不会删除本地代码文件或历史会话。")
            }
            .task {
                if appState.selectedHost != nil {
                    async let c: Void = appState.conversations.isEmpty ? appState.refreshConversations(includeArchived: true) : ()
                    async let p: Void = appState.projects.isEmpty ? appState.refreshProjects(force: false, silent: true) : ()
                    _ = await (c, p)
                }
                seedDefaultExpandedProjectsIfNeeded()
                if let pending = appState.pendingNavigationConversation {
                    appState.pendingNavigationConversation = nil
                    navPath.append(WorkspaceNavTarget.conversation(pending))
                }
            }
            .onChange(of: appState.pendingNavigationConversation) { _, target in
                if let target {
                    appState.pendingNavigationConversation = nil
                    navPath.append(WorkspaceNavTarget.conversation(target))
                }
            }
            .onChange(of: appState.projects) { _, newProjects in
                if case .project(let pid) = projectScope,
                   !newProjects.contains(where: { $0.id == pid }) {
                    projectScope = .all
                }
                seedDefaultExpandedProjectsIfNeeded()
            }
        }
    }

    // MARK: - 主体内容区

    @ViewBuilder
    private var contentArea: some View {
        if appState.selectedHost == nil {
            emptyHostGuide
        } else if appState.isLoadingConversations && appState.conversations.isEmpty && appState.projects.isEmpty {
            ProgressView("正在同步电脑工作区与会话…")
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if let error = appState.conversationsError, appState.conversations.isEmpty && appState.projects.isEmpty {
            VStack(spacing: 14) {
                Image(systemName: "wifi.exclamationmark")
                    .font(.system(size: 32, weight: .light))
                    .foregroundStyle(LiquidGlassTheme.warningAmber)
                Text("暂时无法读取电脑会话")
                    .font(.headline)
                Text(error)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 28)
                Button {
                    Task { await appState.connectActiveHost(forceNewGeneration: true) }
                } label: {
                    Text("重试连接")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(colorScheme == .dark ? Color(white: 0.08) : .white)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 9)
                        .background(colorScheme == .dark ? Color(white: 0.90) : LiquidGlassTheme.brandBlue, in: Capsule())
                }
                .buttonStyle(.plain)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if showsWorkspaceTree {
            workspaceTreeList
        } else if filteredConversations.isEmpty {
            emptyFilteredGuide
        } else {
            timelineList
        }
    }

    // MARK: - 模式 1：Codex × Antigravity 桌面端一体化工作区树

    private var workspaceTreeList: some View {
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let attention = attentionSpotlightConversations
        let running = runningSpotlightConversations
        let projects = sortedRealProjects
        let globalConvs = globalActiveConversations

        return Group {
            if !query.isEmpty && attention.isEmpty && running.isEmpty && projects.isEmpty && globalConvs.isEmpty {
                emptyFilteredGuide
            } else {
                List {
                    // 0. 最高优先级：待决策与未查看新汇报置顶提醒区
                    if !attention.isEmpty {
                        Section {
                            ForEach(attention) { conv in
                                conversationRow(conv, showProjectBadge: true)
                            }
                        } header: {
                            sectionHeader(
                                title: "待处理提醒",
                                count: attention.count,
                                titleColor: LiquidGlassTheme.infoText(for: colorScheme)
                            )
                        }
                    }

                    // 1. 进行中与后台待命焦点区（跨项目直达正在运行或待命的现场）
                    if !running.isEmpty {
                        Section {
                            ForEach(running) { conv in
                                conversationRow(conv, showProjectBadge: true)
                            }
                        } header: {
                            sectionHeader(
                                title: running.contains(where: \.isStandby) ? "进行中与待命" : "进行中",
                                count: running.count,
                                titleColor: LiquidGlassTheme.successText(for: colorScheme)
                            )
                        }
                    }

                    // 2. 项目工作区折叠树（每个项目一张干净分组卡片，内置新建会话 / 代码浏览 / 详情入口）
                    if !projects.isEmpty {
                        ForEach(Array(projects.enumerated()), id: \.element.id) { idx, project in
                            projectWorkspaceSection(
                                project,
                                isFirstProjectSection: idx == 0,
                                totalProjectCount: projects.count,
                                searchQuery: query
                            )
                        }
                    } else if query.isEmpty {
                        // 无项目时提供轻量引导卡片，鼓励绑定本地代码目录
                        Section {
                            Button {
                                activeSheet = .createProject
                            } label: {
                                HStack(spacing: 12) {
                                    ZStack {
                                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                                            .fill(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme))
                                            .frame(width: 36, height: 36)
                                        AgyGlyph(kind: .newProject, size: 18, weight: 1.7)
                                            .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                    }

                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("添加本地项目工作区")
                                            .font(.system(size: 14.5, weight: .semibold))
                                            .foregroundStyle(.primary)
                                        Text("按代码仓库归类会话，支持查看分支与远程代码文件")
                                            .font(.system(size: 12))
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                    }

                                    Spacer(minLength: 4)

                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 11.5, weight: .semibold))
                                        .foregroundStyle(.tertiary)
                                }
                                .padding(.vertical, 3)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .listRowBackground(cardSurface)
                            .listRowInsets(EdgeInsets(top: 11, leading: 14, bottom: 11, trailing: 14))
                        } header: {
                            sectionHeader(title: "项目工作区", count: 0)
                        }
                    }

                    // 3. 全局工作区（独立对话）
                    if !globalConvs.isEmpty || query.isEmpty {
                        globalWorkspaceSection(conversations: globalConvs, searchQuery: query)
                    }

                    if appState.nextConversationsPageToken != nil {
                        loadMoreFooterRow
                    }
                }
                .listStyle(.insetGrouped)
                .listSectionSpacing(14)
                .contentMargins(.top, 0, for: .scrollContent)
                .scrollContentBackground(.hidden)
                .scrollEdgeEffectStyle(.soft, for: .all)
                .scrollDismissesKeyboard(.interactively)
                .refreshable {
                    async let c: Void = appState.refreshConversations(includeArchived: true)
                    async let p: Void = appState.refreshProjects(force: true, silent: true)
                    _ = await (c, p)
                }
            }
        }
    }

    @ViewBuilder
    private func projectWorkspaceSection(
        _ project: ProjectSummary,
        isFirstProjectSection: Bool,
        totalProjectCount: Int,
        searchQuery: String
    ) -> some View {
        let allConvs = conversationsForProject(project.id)
        let matchingConvs = searchQuery.isEmpty ? allConvs : allConvs.filter { matchesSearch($0, query: searchQuery) }
        let isExpanded = !searchQuery.isEmpty || expandedProjectIds.contains(project.id)
        let previewLimit = searchQuery.isEmpty ? 5 : 10
        let visibleConvs = Array(matchingConvs.prefix(previewLimit))
        let runningCount = runningCountForProject(project)
        let totalCount = max(allConvs.count, project.activeConversationCount)
        let hasMissingDir = !project.folders.isEmpty && !project.hasExistingFolder

        Section {
            // 顶部工作区头行：轻点展开/折叠，右侧一键新建会话 + 项目管理菜单
            HStack(alignment: .center, spacing: 11) {
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    withAnimation(.snappy(duration: 0.24)) {
                        if expandedProjectIds.contains(project.id) {
                            expandedProjectIds.remove(project.id)
                        } else {
                            expandedProjectIds.insert(project.id)
                        }
                    }
                } label: {
                    HStack(alignment: .center, spacing: 11) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .fill(
                                    isExpanded
                                        ? LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme)
                                        : LiquidGlassTheme.cardSurfaceNested(for: colorScheme)
                                )
                                .frame(width: 32, height: 32)
                            AgyGlyph(
                                kind: isExpanded ? .workspaceFolderOpen : .workspaceFolder,
                                size: 17,
                                weight: 1.7
                            )
                            .foregroundStyle(isExpanded ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .secondary)
                        }

                        VStack(alignment: .leading, spacing: 3.5) {
                            HStack(alignment: .center, spacing: 6) {
                                Text(project.name)
                                    .font(.system(size: 15.5, weight: .semibold))
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)

                                if hasMissingDir {
                                    StatusBadgePill(text: "目录缺失", tone: .warning)
                                } else if !isExpanded && runningCount > 0 {
                                    StatusBadgePill(text: "\(runningCount) 进行中", showPulseDot: true, tone: .success)
                                }
                            }

                            HStack(spacing: 6) {
                                if let branch = project.primaryGitBranch, !branch.isEmpty {
                                    HStack(spacing: 3) {
                                        AgyGlyph(kind: .gitBranch, size: 10.5, weight: 1.75)
                                            .foregroundStyle(LiquidGlassTheme.neutralMetaAccent(for: colorScheme))
                                            .fixedSize()
                                        Text(branch)
                                            .font(.system(size: 11, weight: .medium, design: .monospaced))
                                            .foregroundStyle(LiquidGlassTheme.neutralMetaAccent(for: colorScheme))
                                            .lineLimit(1)
                                            .truncationMode(.tail)
                                    }
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .frame(maxWidth: 98, alignment: .leading)
                                    .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: Capsule())
                                }

                                Text("\(totalCount) 个会话")
                                    .font(.system(size: 11.5).monospacedDigit())
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                                    .fixedSize(horizontal: true, vertical: false)
                            }
                        }

                        Spacer(minLength: 4)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                // 右侧高频直达：一键在该项目新建会话
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    activeSheet = .newConversation(projectId: project.id)
                } label: {
                    AgyGlyph(kind: .compose, size: 16.5, weight: 1.75)
                        .foregroundStyle(.secondary)
                        .frame(width: 30, height: 30)
                        .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: Circle())
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("在 \(project.name) 新建会话")

                // 项目管理菜单（详情 / 文件浏览器 / 编辑 / 删除）
                Menu {
                    Button {
                        navPath.append(WorkspaceNavTarget.projectDetail(project))
                    } label: {
                        Label("项目详情与全部会话", systemImage: "list.bullet.rectangle")
                    }

                    if project.hasExistingFolder {
                        Button {
                            activeSheet = .browseFiles(project)
                        } label: {
                            Label("浏览项目代码文件", systemImage: "doc.text.magnifyingglass")
                        }
                    }

                    Button {
                        activeSheet = .newConversation(projectId: project.id)
                    } label: {
                        Label("在此项目新建会话", systemImage: "square.and.pencil")
                    }

                    Divider()

                    Button {
                        activeSheet = .editProject(project)
                    } label: {
                        Label("编辑项目设置", systemImage: "pencil")
                    }

                    Button(role: .destructive) {
                        pendingDeleteProject = project
                    } label: {
                        Label("移除项目", systemImage: "trash")
                    }
                } label: {
                    AgyGlyph(kind: .moreDots, size: 16.5, weight: 1.75)
                        .foregroundStyle(.tertiary)
                        .frame(width: 26, height: 30)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("管理项目 \(project.name)")

                Image(systemName: "chevron.right")
                    .font(.system(size: 10.5, weight: .semibold))
                    .foregroundStyle(.tertiary)
                    .rotationEffect(.degrees(isExpanded ? 90 : 0))
                    .animation(.snappy(duration: 0.2), value: isExpanded)
            }
            .listRowInsets(EdgeInsets(top: 11.5, leading: 14, bottom: 11.5, trailing: 13))
            .listRowBackground(cardSurface)
            .alignmentGuide(.listRowSeparatorLeading) { _ in 14 }
            .contextMenu {
                Button("项目详情与全部会话", systemImage: "list.bullet.rectangle") {
                    navPath.append(WorkspaceNavTarget.projectDetail(project))
                }
                if project.hasExistingFolder {
                    Button("浏览项目代码文件", systemImage: "doc.text.magnifyingglass") {
                        activeSheet = .browseFiles(project)
                    }
                }
                Button("在此项目新建会话", systemImage: "square.and.pencil") {
                    activeSheet = .newConversation(projectId: project.id)
                }
                Divider()
                Button("编辑项目设置", systemImage: "pencil") {
                    activeSheet = .editProject(project)
                }
                Button("移除项目", systemImage: "trash", role: .destructive) {
                    pendingDeleteProject = project
                }
            }

            // 展开后的项目内会话线程列表
            if isExpanded {
                if visibleConvs.isEmpty {
                    Button {
                        activeSheet = .newConversation(projectId: project.id)
                    } label: {
                        HStack(spacing: 8) {
                            AgyGlyph(kind: .plus, size: 13, weight: 1.8)
                                .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                            Text(searchQuery.isEmpty ? "发起「\(project.name)」的首个会话" : "此项目下暂无匹配会话")
                                .font(.system(size: 13.5, weight: .medium))
                                .foregroundStyle(.secondary)
                            Spacer()
                        }
                        .padding(.leading, 6)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .listRowInsets(EdgeInsets(top: 11, leading: 16, bottom: 11, trailing: 14))
                    .listRowBackground(cardSurface)
                } else {
                    ForEach(visibleConvs) { conv in
                        conversationRow(conv, showProjectBadge: false, isWorkspaceChild: true)
                    }

                    if matchingConvs.count > previewLimit || totalCount > visibleConvs.count {
                        NavigationLink(value: WorkspaceNavTarget.projectDetail(project)) {
                            HStack(spacing: 6) {
                                Text("查看全部 \(max(totalCount, matchingConvs.count)) 个会话")
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                Spacer()
                            }
                            .padding(.leading, 3)
                        }
                        .listRowInsets(EdgeInsets(top: 10.5, leading: 15, bottom: 10.5, trailing: 14))
                        .listRowBackground(cardSurface)
                    }
                }
            }
        } header: {
            if isFirstProjectSection {
                HStack(spacing: 6) {
                    Text("项目工作区")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(.secondary)
                    Text("\(totalProjectCount)")
                        .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                        .foregroundStyle(.tertiary)

                    Spacer()

                    Button {
                        UIImpactFeedbackGenerator(style: .light).impactOccurred()
                        activeSheet = .createProject
                    } label: {
                        HStack(spacing: 4) {
                            AgyGlyph(kind: .newProject, size: 12.5, weight: 1.75)
                            Text("新建项目")
                                .font(.system(size: 12, weight: .semibold))
                        }
                        .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme), in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
                .textCase(nil)
                .padding(.top, 2)
                .padding(.bottom, 2)
            }
        }
    }

    @ViewBuilder
    private func globalWorkspaceSection(conversations: [RemoteConversation], searchQuery: String) -> some View {
        let expanded = !searchQuery.isEmpty || isGlobalExpanded
        Section {
            HStack(alignment: .center, spacing: 11) {
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    withAnimation(.snappy(duration: 0.24)) {
                        isGlobalExpanded.toggle()
                    }
                } label: {
                    HStack(alignment: .center, spacing: 11) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .fill(LiquidGlassTheme.cardSurfaceNested(for: colorScheme))
                                .frame(width: 32, height: 32)
                            AgyGlyph(kind: .globalOrbit, size: 17, weight: 1.65)
                                .foregroundStyle(.secondary)
                        }

                        VStack(alignment: .leading, spacing: 2.5) {
                            Text("全局工作区")
                                .font(.system(size: 15.5, weight: .semibold))
                                .foregroundStyle(.primary)
                            Text("\(conversations.count) 个独立会话")
                                .font(.system(size: 11.5).monospacedDigit())
                                .foregroundStyle(.secondary)
                        }

                        Spacer(minLength: 4)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    activeSheet = .newConversation(projectId: nil)
                } label: {
                    AgyGlyph(kind: .compose, size: 16.5, weight: 1.75)
                        .foregroundStyle(.secondary)
                        .frame(width: 30, height: 30)
                        .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: Circle())
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("新建全局会话")

                Image(systemName: "chevron.right")
                    .font(.system(size: 10.5, weight: .semibold))
                    .foregroundStyle(.tertiary)
                    .rotationEffect(.degrees(expanded ? 90 : 0))
                    .animation(.snappy(duration: 0.2), value: expanded)
            }
            .listRowInsets(EdgeInsets(top: 11.5, leading: 14, bottom: 11.5, trailing: 13))
            .listRowBackground(cardSurface)
            .alignmentGuide(.listRowSeparatorLeading) { _ in 14 }

            if expanded {
                if conversations.isEmpty {
                    Button {
                        activeSheet = .newConversation(projectId: nil)
                    } label: {
                        HStack(spacing: 8) {
                            AgyGlyph(kind: .plus, size: 13, weight: 1.8)
                                .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                            Text("发起新的独立会话")
                                .font(.system(size: 13.5, weight: .medium))
                                .foregroundStyle(.secondary)
                            Spacer()
                        }
                        .padding(.leading, 6)
                    }
                    .buttonStyle(.plain)
                    .listRowInsets(EdgeInsets(top: 11, leading: 16, bottom: 11, trailing: 14))
                    .listRowBackground(cardSurface)
                } else {
                    ForEach(conversations) { conv in
                        conversationRow(conv, showProjectBadge: false, isWorkspaceChild: true)
                    }
                }
            }
        } header: {
            sectionHeader(title: "独立对话", count: conversations.count)
        }
    }

    // MARK: - 模式 2：按时间线平铺视图

    private var timelineList: some View {
        List {
            ForEach(timelineSections) { bucket in
                Section {
                    ForEach(bucket.items) { conv in
                        conversationRow(conv, showProjectBadge: projectScope == .all)
                    }
                } header: {
                    sectionHeader(
                        title: bucket.title,
                        count: bucket.items.count,
                        titleColor: bucket.id == "sec-attention"
                            ? LiquidGlassTheme.infoText(for: colorScheme)
                            : (bucket.isRunningHighlight ? LiquidGlassTheme.successText(for: colorScheme) : .secondary)
                    )
                }
            }

            if appState.nextConversationsPageToken != nil {
                loadMoreFooterRow
            }
        }
        .listStyle(.insetGrouped)
        .listSectionSpacing(14)
        .contentMargins(.top, 0, for: .scrollContent)
        .scrollContentBackground(.hidden)
        .scrollEdgeEffectStyle(.soft, for: .all)
        .scrollDismissesKeyboard(.interactively)
        .refreshable {
            async let c: Void = appState.refreshConversations(includeArchived: true)
            async let p: Void = appState.refreshProjects(force: false, silent: true)
            _ = await (c, p)
        }
    }

    // MARK: - 公共 Section Header & 筛选菜单 & 搜索栏

    private func sectionHeader(title: String, count: Int, titleColor: Color = .secondary) -> some View {
        HStack(spacing: 6) {
            Text(title)
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(titleColor)
            if count > 0 {
                Text("\(count)")
                    .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                    .foregroundStyle(.tertiary)
            }
            Spacer()
        }
        .textCase(nil)
        .padding(.top, 2)
        .padding(.bottom, 2)
    }

    private var filterMenuPill: some View {
        Menu {
            if hasActiveFilter {
                Button {
                    withAnimation(.snappy(duration: 0.2)) {
                        filter = .active
                        projectScope = .all
                    }
                } label: {
                    Label("重置全部筛选", systemImage: "arrow.counterclockwise")
                }
                Divider()
            }

            Section("视图模式") {
                Button {
                    withAnimation(.snappy(duration: 0.2)) { viewMode = .workspaces }
                } label: {
                    HStack {
                        Label("按项目工作区", systemImage: "folder")
                        if viewMode == .workspaces { Image(systemName: "checkmark") }
                    }
                }
                Button {
                    withAnimation(.snappy(duration: 0.2)) { viewMode = .timeline }
                } label: {
                    HStack {
                        Label("按时间流", systemImage: "clock")
                        if viewMode == .timeline { Image(systemName: "checkmark") }
                    }
                }
            }

            Section("状态筛选") {
                ForEach(ConversationFilterTab.allCases) { tab in
                    Button {
                        withAnimation(.snappy(duration: 0.2)) {
                            filter = tab
                        }
                    } label: {
                        HStack {
                            Label(tab.rawValue, systemImage: tab.symbolName)
                            if filter == tab {
                                Image(systemName: "checkmark")
                            }
                        }
                    }
                }
            }

            Section("按项目筛选") {
                Button {
                    withAnimation(.snappy(duration: 0.2)) { projectScope = .all }
                } label: {
                    HStack {
                        Label("全部项目", systemImage: "square.stack")
                        if projectScope == .all { Image(systemName: "checkmark") }
                    }
                }

                Button {
                    withAnimation(.snappy(duration: 0.2)) { projectScope = .global }
                } label: {
                    HStack {
                        Label("全局工作区", systemImage: "globe")
                        if projectScope == .global { Image(systemName: "checkmark") }
                    }
                }

                ForEach(appState.nonGlobalProjects) { proj in
                    Button {
                        withAnimation(.snappy(duration: 0.2)) { projectScope = .project(proj.id) }
                    } label: {
                        HStack {
                            Label(proj.name, systemImage: "folder")
                            if projectScope == .project(proj.id) { Image(systemName: "checkmark") }
                        }
                    }
                }
            }
        } label: {
            HStack(spacing: 4) {
                if hasActiveFilter {
                    Circle()
                        .fill(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                        .frame(width: 5.5, height: 5.5)
                }
                Text(scopeButtonTitle)
                    .font(.system(size: 13, weight: hasActiveFilter ? .semibold : .medium))
                    .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.system(size: 9.5, weight: .semibold))
                    .opacity(0.75)
            }
            .foregroundStyle(hasActiveFilter ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .secondary)
            .padding(.horizontal, 4)
        }
    }

    private var compactSearchBar: some View {
        HStack(spacing: 8) {
            AgyGlyph(kind: .search, size: 16.5, weight: 1.75)
                .foregroundStyle(.secondary)

            TextField("搜索项目、分支或会话…", text: $searchText)
                .font(.system(size: 14.5))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .focused($isSearchFocused)

            if !searchText.isEmpty {
                Button {
                    searchText = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 14))
                        .foregroundStyle(.tertiary)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8.5)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(cardBorder, lineWidth: 0.7)
        )
        .padding(.horizontal, 16)
        .padding(.top, 6)
        .padding(.bottom, 6)
    }

    // MARK: - 会话行与管理手势

    @ViewBuilder
    private func conversationRow(
        _ conv: RemoteConversation,
        showProjectBadge: Bool,
        isWorkspaceChild: Bool = false
    ) -> some View {
        NavigationLink(value: WorkspaceNavTarget.conversation(conv)) {
            WeChatStyleConversationRow(conversation: conv, showProjectBadge: showProjectBadge)
        }
        .listRowInsets(EdgeInsets(
            top: isWorkspaceChild ? 11.5 : 12.5,
            leading: isWorkspaceChild ? 18 : 15,
            bottom: isWorkspaceChild ? 11.5 : 12.5,
            trailing: 14
        ))
        .listRowBackground(cardSurface)
        .alignmentGuide(.listRowSeparatorLeading) { _ in isWorkspaceChild ? 18 : 15 }
        .swipeActions(edge: .leading, allowsFullSwipe: true) {
            Button {
                Task {
                    await appState.updateConversationAnnotations(
                        conversationId: conv.id,
                        pinned: !conv.isPinned
                    )
                }
            } label: {
                Label(conv.isPinned ? "取消置顶" : "置顶", systemImage: conv.isPinned ? "pin.slash" : "pin")
            }
            .tint(LiquidGlassTheme.brandBlue)

            Button {
                Task {
                    await appState.updateConversationAnnotations(
                        conversationId: conv.id,
                        starred: !conv.isStarred
                    )
                }
            } label: {
                Label(conv.isStarred ? "取消星标" : "星标", systemImage: conv.isStarred ? "star.slash" : "star")
            }
            .tint(LiquidGlassTheme.warningAmber)
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            Button(role: .destructive) {
                pendingDeleteConversation = conv
            } label: {
                Label("删除", systemImage: "trash")
            }

            Button {
                Task {
                    await appState.updateConversationAnnotations(
                        conversationId: conv.id,
                        archived: !conv.isArchived
                    )
                }
            } label: {
                Label(conv.isArchived ? "恢复" : "归档", systemImage: conv.isArchived ? "tray.and.arrow.up" : "archivebox")
            }
            .tint(LiquidGlassTheme.neutralMetaAccent(for: colorScheme))
        }
        .contextMenu {
            Button("重命名", systemImage: "pencil") {
                renameDraft = conv.displayTitle
                renamingConversation = conv
            }
            Button(conv.isPinned ? "取消置顶" : "置顶会话", systemImage: conv.isPinned ? "pin.slash" : "pin") {
                Task { await appState.updateConversationAnnotations(conversationId: conv.id, pinned: !conv.isPinned) }
            }
            Button(conv.isStarred ? "取消星标" : "添加星标", systemImage: conv.isStarred ? "star.slash" : "star") {
                Task { await appState.updateConversationAnnotations(conversationId: conv.id, starred: !conv.isStarred) }
            }
            Button(conv.isArchived ? "取消归档" : "归档会话", systemImage: "archivebox") {
                Task { await appState.updateConversationAnnotations(conversationId: conv.id, archived: !conv.isArchived) }
            }
            Divider()
            Button("永久删除", systemImage: "trash", role: .destructive) {
                pendingDeleteConversation = conv
            }
        }
    }

    private var loadMoreFooterRow: some View {
        HStack {
            Spacer()
            if appState.isLoadingMoreConversations {
                HStack(spacing: 8) {
                    ProgressView()
                        .controlSize(.small)
                    Text("正在加载更多会话…")
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(.secondary)
                }
                .padding(.vertical, 10)
            } else {
                Button {
                    Task {
                        await appState.loadMoreConversations(includeArchived: true)
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.down.circle")
                            .font(.system(size: 13.5, weight: .medium))
                        Text("加载更多历史会话")
                            .font(.system(size: 13.5, weight: .medium))
                    }
                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .background(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme), in: Capsule())
                }
                .buttonStyle(.plain)
                .padding(.vertical, 6)
            }
            Spacer()
        }
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private var emptyFilteredGuide: some View {
        ContentUnavailableView {
            Label(searchText.isEmpty ? "暂无会话" : "没有匹配的项目或会话", systemImage: "text.bubble")
        } description: {
            Text(searchText.isEmpty ? "点击右上角即可发起新会话。" : "尝试更换关键词或切换筛选范围。")
        } actions: {
            if hasActiveFilter || !searchText.isEmpty {
                Button("查看全部会话") {
                    withAnimation(.snappy(duration: 0.2)) {
                        filter = .active
                        projectScope = .all
                        searchText = ""
                    }
                }
                .buttonStyle(.glass)
            } else {
                Button {
                    activeSheet = .newConversation(projectId: initialNewProjectId)
                } label: {
                    Text("新建会话")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(colorScheme == .dark ? Color(white: 0.08) : .white)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 9)
                        .background(colorScheme == .dark ? Color(white: 0.90) : LiquidGlassTheme.brandBlue, in: Capsule())
                }
                .buttonStyle(.plain)
            }
        }
    }

    private var emptyHostGuide: some View {
        VStack(spacing: 14) {
            AgyGlyph(kind: .hostTerminal, size: 42, weight: 1.45)
                .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))

            Text("尚未连接电脑")
                .font(.title3.weight(.semibold))

            Text("暂未连接到电脑，请确认电脑端服务正在运行。")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 32)

            Button {
                Task { await appState.connectActiveHost(forceNewGeneration: true) }
            } label: {
                Text("重新连接")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(colorScheme == .dark ? Color(white: 0.08) : .white)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 9)
                    .background(colorScheme == .dark ? Color(white: 0.90) : LiquidGlassTheme.brandBlue, in: Capsule())
            }
            .buttonStyle(.plain)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: - Helpers

    private func sortConversations(_ list: [RemoteConversation]) -> [RemoteConversation] {
        list.map { ($0, $0.updatedDate ?? .distantPast) }
            .sorted { lhs, rhs in
                if lhs.0.runState.isActive != rhs.0.runState.isActive {
                    return lhs.0.runState.isActive
                }
                if lhs.0.isPinned != rhs.0.isPinned { return lhs.0.isPinned }
                return lhs.1 > rhs.1
            }
            .map(\.0)
    }

    private func conversationsForProject(_ projectId: String) -> [RemoteConversation] {
        let matched = appState.conversations.filter { conv in
            !conv.isArchived && conv.metadata?.projectId == projectId
        }
        return sortConversations(matched)
    }

    private func runningCountForProject(_ project: ProjectSummary) -> Int {
        let localRun = appState.conversations.filter {
            !$0.isArchived && $0.metadata?.projectId == project.id && $0.runState.isActive
        }.count
        return max(localRun, project.runningConversationCount)
    }

    private func latestActivityDate(for project: ProjectSummary) -> Date {
        let convMax = appState.conversations
            .filter { !$0.isArchived && $0.metadata?.projectId == project.id }
            .compactMap(\.updatedDate)
            .max()
        let projDate = project.lastActiveDate
        switch (convMax, projDate) {
        case (let a?, let b?): return max(a, b)
        case (let a?, nil): return a
        case (nil, let b?): return b
        case (nil, nil): return .distantPast
        }
    }

    private func matchesSearch(_ conv: RemoteConversation, query: String) -> Bool {
        conv.displayTitle.localizedCaseInsensitiveContains(query)
            || (conv.state?.summary?.localizedCaseInsensitiveContains(query) ?? false)
            || appState.projectDisplayName(for: conv).localizedCaseInsensitiveContains(query)
    }

    private func seedDefaultExpandedProjectsIfNeeded() {
        let projects = sortedRealProjects
        guard !projects.isEmpty, !hasInitializedExpanded else { return }
        hasInitializedExpanded = true
        var initial: Set<String> = []
        for proj in projects where runningCountForProject(proj) > 0 {
            initial.insert(proj.id)
        }
        for proj in projects.prefix(2) {
            initial.insert(proj.id)
        }
        expandedProjectIds = initial
    }
}

/// 极简呼吸感线程行组件（复用于一体化工作区、项目详情与进行中会话页）
/// - 仅在运行中显示绿色脉冲点，未进行不显示灰点
/// - 只呈现清晰会话名称与轻量时间/项目归属，不堆砌最后一条消息预览
struct WeChatStyleConversationRow: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme
    let conversation: RemoteConversation
    var showProjectBadge: Bool = true

    private var resolvedProjectName: String {
        appState.projectDisplayName(for: conversation)
    }

    private var isRealProject: Bool {
        !appState.isGlobalConversation(conversation) && resolvedProjectName != "全局工作区"
    }

    private var shouldShowProjectMeta: Bool {
        showProjectBadge && isRealProject
    }

    private var needsAttention: Bool {
        appState.isConversationNeedingAttention(conversation)
    }

    private var statusMetaBadge: (text: String, tone: StatusBadgePill.Tone)? {
        if conversation.needsDecision {
            return (conversation.attentionLabel ?? "等待你的决策", .info)
        }
        if needsAttention {
            return (conversation.attentionLabel ?? "新汇报待查看", .info)
        }
        if conversation.isStandby {
            return (conversation.attentionLabel ?? "后台待命中", .warning)
        }
        return nil
    }

    private var shouldShowMetaRow: Bool {
        shouldShowProjectMeta || statusMetaBadge != nil
    }

    var body: some View {
        HStack(alignment: shouldShowMetaRow ? .top : .center, spacing: 9) {
            if conversation.needsDecision {
                LiveStatusDot(color: LiquidGlassTheme.infoBlue, isPulsing: true)
                    .frame(width: 12, height: 20, alignment: .center)
            } else if needsAttention {
                Circle()
                    .fill(LiquidGlassTheme.infoBlue)
                    .frame(width: 7.5, height: 7.5)
                    .frame(width: 12, height: 20, alignment: .center)
            } else if conversation.runState.isActive {
                LiveStatusDot(color: LiquidGlassTheme.onlineGreen, isPulsing: true)
                    .frame(width: 12, height: 20, alignment: .center)
            } else if conversation.isStandby {
                LiveStatusDot(color: LiquidGlassTheme.warningAmber, isPulsing: false)
                    .frame(width: 12, height: 20, alignment: .center)
            }

            VStack(alignment: .leading, spacing: 4.5) {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text(conversation.displayTitle)
                        .font(.system(size: 15.2, weight: (needsAttention || conversation.isLiveOrStandby || conversation.isPinned) ? .semibold : .medium))
                        .foregroundStyle(.primary)
                        .lineLimit(2)
                        .lineSpacing(2)

                    Spacer(minLength: 8)

                    if conversation.isPinned {
                        AgyGlyph(kind: .pin, size: 11, weight: 1.65, filled: true)
                            .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                    }

                    if conversation.isStarred {
                        AgyGlyph(kind: .star, size: 11, weight: 1.55, filled: true)
                            .foregroundStyle(LiquidGlassTheme.warningAmber)
                    }

                    if let date = conversation.updatedDate {
                        Text(Self.formatShortTime(date))
                            .font(.system(size: 12, weight: .regular).monospacedDigit())
                            .foregroundStyle(.tertiary)
                    }
                }

                if shouldShowMetaRow {
                    HStack(spacing: 6) {
                        if let badge = statusMetaBadge {
                            StatusBadgePill(
                                text: badge.text,
                                symbol: nil,
                                showPulseDot: false,
                                tone: badge.tone
                            )
                        }

                        if shouldShowProjectMeta {
                            Text(resolvedProjectName)
                                .font(.system(size: 11.5, weight: .medium))
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                                .padding(.horizontal, 6.5)
                                .padding(.vertical, 2)
                                .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                        }
                    }
                }
            }
        }
        .contentShape(Rectangle())
    }

    private static func formatShortTime(_ date: Date) -> String {
        let cal = Calendar.current
        let diff = Int(Date().timeIntervalSince(date))
        if diff >= 0 && diff < 60 {
            return "刚刚"
        } else if diff >= 60 && diff < 3600 {
            return "\(diff / 60)分钟前"
        } else if cal.isDateInToday(date) {
            return date.formatted(date: .omitted, time: .shortened)
        } else if cal.isDateInYesterday(date) {
            return "昨天"
        } else {
            return date.formatted(.dateTime.month(.defaultDigits).day(.defaultDigits))
        }
    }
}
