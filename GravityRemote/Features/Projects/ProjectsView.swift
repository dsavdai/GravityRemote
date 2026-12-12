import SwiftUI

// MARK: - 1. 项目列表主视图

struct ProjectsView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme

    private enum ProjectRoute: Hashable {
        case detail(ProjectSummary)
        case conversation(RemoteConversation)
    }

    private enum ActiveProjectSheet: Identifiable {
        case createProject
        case editProject(ProjectSummary)
        case newConversation(projectId: String?)
        case browseFiles(ProjectSummary)

        var id: String {
            switch self {
            case .createProject: return "create"
            case .editProject(let p): return "edit-\(p.id)"
            case .newConversation(let pid): return "newconv-\(pid ?? "global")"
            case .browseFiles(let p): return "files-\(p.id)"
            }
        }
    }

    @State private var navPath = NavigationPath()
    @State private var searchText = ""
    @State private var isSearchVisible = false
    @FocusState private var isSearchFocused: Bool
    @State private var showArchivedSection = false
    @State private var activeSheet: ActiveProjectSheet?
    @State private var pendingDeleteProject: ProjectSummary?

    private var cardSurface: Color {
        LiquidGlassTheme.cardSurface(for: colorScheme)
    }

    private var cardBorder: Color {
        LiquidGlassTheme.cardBorder(for: colorScheme)
    }

    private var filteredActiveProjects: [ProjectSummary] {
        filterProjects(appState.nonGlobalProjects.filter { !$0.archived })
    }

    private var filteredArchivedProjects: [ProjectSummary] {
        filterProjects(appState.nonGlobalProjects.filter { $0.archived })
    }

    private func filterProjects(_ items: [ProjectSummary]) -> [ProjectSummary] {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return items }
        return items.filter { p in
            p.name.localizedCaseInsensitiveContains(q)
                || (p.primaryDisplayPath?.localizedCaseInsensitiveContains(q) ?? false)
                || (p.primaryGitBranch?.localizedCaseInsensitiveContains(q) ?? false)
                || p.folders.contains(where: { $0.displayPath.localizedCaseInsensitiveContains(q) })
        }
    }

    private var showGlobalWorkspaceCard: Bool {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        if q.isEmpty { return true }
        return "全局工作区".localizedCaseInsensitiveContains(q) || "global".localizedCaseInsensitiveContains(q)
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

                    if appState.selectedHost == nil {
                        emptyHostView
                    } else if appState.isLoadingProjects && appState.projects.isEmpty {
                        ProgressView("正在同步电脑项目…")
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else {
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 14) {
                                if showGlobalWorkspaceCard {
                                    globalWorkspaceCard(appState.globalProjectSummary)
                                }

                                if filteredActiveProjects.isEmpty && filteredArchivedProjects.isEmpty && !searchText.isEmpty {
                                    ContentUnavailableView(
                                        "没有匹配的项目",
                                        systemImage: "folder.badge.questionmark",
                                        description: Text("请尝试更换项目名称、目录路径或 Git 分支关键词。")
                                    )
                                    .padding(.top, 24)
                                } else {
                                    if !filteredActiveProjects.isEmpty {
                                        sectionHeader(title: "我的项目", count: filteredActiveProjects.count)

                                        ForEach(filteredActiveProjects) { project in
                                            projectCard(project)
                                        }
                                    } else if searchText.isEmpty {
                                        emptyProjectsCard
                                    }

                                    if !filteredArchivedProjects.isEmpty {
                                        Button {
                                            withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
                                                showArchivedSection.toggle()
                                            }
                                        } label: {
                                            HStack(spacing: 6) {
                                                Text("已归档项目")
                                                    .font(.system(size: 13.5, weight: .semibold))
                                                    .foregroundStyle(.secondary)
                                                Text("\(filteredArchivedProjects.count)")
                                                    .font(.system(size: 12, weight: .semibold).monospacedDigit())
                                                    .foregroundStyle(.tertiary)
                                                Spacer()
                                                Image(systemName: "chevron.right")
                                                    .font(.system(size: 11, weight: .semibold))
                                                    .foregroundStyle(.tertiary)
                                                    .rotationEffect(.degrees(showArchivedSection ? 90 : 0))
                                            }
                                            .padding(.horizontal, 4)
                                            .padding(.top, 6)
                                            .contentShape(Rectangle())
                                        }
                                        .buttonStyle(.plain)

                                        if showArchivedSection || !searchText.isEmpty {
                                            ForEach(filteredArchivedProjects) { project in
                                                projectCard(project)
                                                    .opacity(0.82)
                                            }
                                        }
                                    }
                                }
                            }
                            .padding(.horizontal, 16)
                            .padding(.top, 8)
                            .padding(.bottom, 28)
                        }
                        .scrollEdgeEffectStyle(.soft, for: .all)
                        .scrollDismissesKeyboard(.interactively)
                        .refreshable {
                            async let p: Void = appState.refreshProjects(force: true, silent: false)
                            async let c: Void = appState.refreshConversations(includeArchived: true, silent: true)
                            _ = await (p, c)
                        }
                    }
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Text("项目")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundStyle(.primary)
                }
                .sharedBackgroundVisibility(.hidden)

                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        withAnimation(.snappy(duration: 0.22)) {
                            if isSearchVisible {
                                searchText = ""
                                isSearchFocused = false
                                isSearchVisible = false
                            } else {
                                isSearchVisible = true
                                Task { @MainActor in
                                    try? await Task.sleep(for: .milliseconds(80))
                                    if isSearchVisible {
                                        isSearchFocused = true
                                    }
                                }
                            }
                        }
                    } label: {
                        Image(systemName: isSearchVisible ? "xmark.circle.fill" : "magnifyingglass")
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(isSearchVisible ? .secondary : .primary)
                    }
                    .tint(.primary)
                    .disabled(appState.selectedHost == nil)
                    .accessibilityLabel(isSearchVisible ? "关闭搜索" : "搜索项目")

                    Button {
                        activeSheet = .createProject
                    } label: {
                        Image(systemName: "plus")
                            .font(.system(size: 15.5, weight: .semibold))
                            .foregroundStyle(.primary)
                    }
                    .tint(.primary)
                    .disabled(appState.selectedHost == nil)
                    .accessibilityLabel("新建项目")
                }
            }
            .navigationDestination(for: ProjectRoute.self) { route in
                switch route {
                case .detail(let project):
                    ProjectDetailView(project: project)
                case .conversation(let conv):
                    NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
                }
            }
            .navigationDestination(for: RemoteConversation.self) { conv in
                NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
            }
            .sheet(item: $activeSheet) { sheet in
                switch sheet {
                case .createProject:
                    ProjectEditorSheet(existing: nil)
                case .editProject(let proj):
                    ProjectEditorSheet(existing: proj)
                case .newConversation(let pid):
                    NewConversationSheet(initialProjectId: pid) { created in
                        navPath.append(ProjectRoute.conversation(created))
                    }
                case .browseFiles(let proj):
                    ProjectFileBrowserSheet(project: proj)
                }
            }
            .confirmationDialog(
                "移除项目「\(pendingDeleteProject?.name ?? "")」？",
                isPresented: Binding(
                    get: { pendingDeleteProject != nil },
                    set: { if !$0 { pendingDeleteProject = nil } }
                ),
                titleVisibility: .visible
            ) {
                Button("确认移除", role: .destructive) {
                    if let target = pendingDeleteProject {
                        Task {
                            do {
                                try await appState.deleteProject(projectId: target.id)
                            } catch {
                                appState.showBanner("移除失败：\(error.localizedDescription)")
                            }
                        }
                    }
                    pendingDeleteProject = nil
                }
                Button("取消", role: .cancel) { pendingDeleteProject = nil }
            } message: {
                Text("仅移除 Antigravity 项目记录，不会删除本地磁盘文件。")
            }
            .task {
                if appState.selectedHost != nil && appState.projects.isEmpty {
                    await appState.refreshProjects(force: false, silent: false)
                }
            }
        }
    }

    private var compactSearchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(.secondary)

            TextField("搜索项目、路径或分支…", text: $searchText)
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
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(cardBorder, lineWidth: 0.7)
        )
        .padding(.horizontal, 16)
        .padding(.top, 6)
        .padding(.bottom, 4)
    }

    private func sectionHeader(title: String, count: Int) -> some View {
        HStack(spacing: 6) {
            Text(title)
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundStyle(.secondary)
            Text("\(count)")
                .font(.system(size: 12, weight: .semibold).monospacedDigit())
                .foregroundStyle(.tertiary)
            Spacer()
        }
        .padding(.horizontal, 4)
        .padding(.top, 2)
    }

    private func globalWorkspaceCard(_ project: ProjectSummary) -> some View {
        let localGlobalConvs = appState.conversations.filter { appState.isGlobalConversation($0) && !$0.isArchived }
        let convCount = max(project.activeConversationCount, localGlobalConvs.count)
        let runningCount = max(project.runningConversationCount, localGlobalConvs.filter { $0.runState.isActive }.count)

        return Button {
            navPath.append(ProjectRoute.detail(project))
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .fill(
                            LinearGradient(
                                colors: colorScheme == .dark
                                    ? [Color.white.opacity(0.11), Color.white.opacity(0.05)]
                                    : [LiquidGlassTheme.brandBlue.opacity(0.22), LiquidGlassTheme.brandCyan.opacity(0.16)],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            )
                        )
                        .frame(width: 44, height: 44)
                    Image(systemName: "globe.asia.australia.fill")
                        .font(.system(size: 20, weight: .medium))
                        .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        Text("全局工作区")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(.primary)

                        Text("默认")
                            .font(.system(size: 10.5, weight: .semibold))
                            .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                            .padding(.horizontal, 6.5)
                            .padding(.vertical, 2)
                            .background(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme), in: Capsule())

                        Spacer(minLength: 4)

                        if runningCount > 0 {
                            runningPill(count: runningCount)
                        }
                    }

                    HStack(spacing: 10) {
                        Label("\(convCount) 个会话", systemImage: "bubble.left.and.bubble.right")
                        if project.totalTokens > 0 {
                            Label(TokenNumberFormatter.chinese(project.totalTokens), systemImage: "sum")
                        }
                        Spacer(minLength: 0)
                        if let date = project.lastActiveDate {
                            Text(ProjectTimeFormatter.short(date))
                                .foregroundStyle(.tertiary)
                        }
                    }
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                }

                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(.tertiary)
            }
            .padding(14)
            .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(
                        colorScheme == .dark ? Color.white.opacity(0.14) : LiquidGlassTheme.brandBlue.opacity(0.16),
                        lineWidth: 0.85
                    )
            )
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("在此新建会话", systemImage: "square.and.pencil") {
                activeSheet = .newConversation(projectId: nil)
            }
        }
    }

    private func projectCard(_ project: ProjectSummary) -> some View {
        let matchedConvs = appState.conversations.filter {
            $0.metadata?.projectId == project.id && !$0.isArchived
        }
        let convCount = max(project.activeConversationCount, matchedConvs.count)
        let runningCount = max(project.runningConversationCount, matchedConvs.filter { $0.runState.isActive }.count)
        let missingDir = !project.folders.isEmpty && !project.hasExistingFolder
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)

        return Button {
            navPath.append(ProjectRoute.detail(project))
        } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 11) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(project.archived ? LiquidGlassTheme.cardSurfaceNested(for: colorScheme) : LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme))
                            .frame(width: 40, height: 40)
                        Image(systemName: project.archived ? "archivebox.fill" : "folder.fill")
                            .font(.system(size: 17, weight: .medium))
                            .foregroundStyle(project.archived ? .secondary : accent)
                    }

                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            Text(project.name)
                                .font(.system(size: 15.5, weight: .semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)

                            if missingDir {
                                StatusBadgePill(text: "目录缺失", tone: .warning)
                            }

                            Spacer(minLength: 4)

                            if runningCount > 0 {
                                runningPill(count: runningCount)
                            }
                        }

                        if let path = project.primaryDisplayPath, !path.isEmpty {
                            Text(project.folders.count > 1 ? "\(path) 等 \(project.folders.count) 个目录" : path)
                                .font(.system(size: 12, design: .monospaced))
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                                .truncationMode(.head)
                        } else {
                            Text("未绑定本地目录")
                                .font(.system(size: 12))
                                .foregroundStyle(.tertiary)
                        }
                    }
                }

                HStack(spacing: 8) {
                    if let branch = project.primaryGitBranch, !branch.isEmpty {
                        MaxWidthClampedLayout(maxWidth: 136) {
                            HStack(spacing: 3.5) {
                                Image(systemName: "arrow.triangle.branch")
                                    .font(.system(size: 10, weight: .semibold))
                                Text(branch)
                                    .font(.system(size: 11, weight: .medium, design: .monospaced))
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                            }
                            .foregroundStyle(LiquidGlassTheme.neutralMetaAccent(for: colorScheme))
                            .padding(.horizontal, 7.5)
                            .padding(.vertical, 3)
                            .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: Capsule())
                        }
                    }

                    Label("\(convCount) 个会话", systemImage: "bubble.left")
                        .font(.system(size: 11.5))
                        .foregroundStyle(.secondary)
                        .lineLimit(1)

                    if project.totalTokens > 0 {
                        Text("·")
                            .foregroundStyle(.quaternary)
                        Text(TokenNumberFormatter.chinese(project.totalTokens))
                            .font(.system(size: 11.5).monospacedDigit())
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }

                    Spacer(minLength: 4)

                    if let date = project.lastActiveDate {
                        Text(ProjectTimeFormatter.short(date))
                            .font(.system(size: 11.5))
                            .foregroundStyle(.tertiary)
                            .lineLimit(1)
                    }
                }
            }
            .padding(14)
            .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(cardBorder, lineWidth: 0.7)
            )
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("在此新建会话", systemImage: "square.and.pencil") {
                activeSheet = .newConversation(projectId: project.id)
            }
            if project.hasExistingFolder {
                Button("浏览项目文件", systemImage: "doc.text.magnifyingglass") {
                    activeSheet = .browseFiles(project)
                }
            }
            Button("编辑项目与目录", systemImage: "pencil") {
                activeSheet = .editProject(project)
            }
            Button(project.archived ? "恢复项目" : "归档项目", systemImage: project.archived ? "tray.and.arrow.up" : "archivebox") {
                Task {
                    do {
                        _ = try await appState.updateProject(projectId: project.id, archived: !project.archived)
                    } catch {
                        appState.showBanner("操作失败：\(error.localizedDescription)")
                    }
                }
            }
            Divider()
            Button("移除项目记录", systemImage: "trash", role: .destructive) {
                pendingDeleteProject = project
            }
        }
    }

    private func runningPill(count: Int) -> some View {
        StatusBadgePill(text: "\(count) 进行中", showPulseDot: true, tone: .success)
    }

    private var emptyProjectsCard: some View {
        VStack(spacing: 12) {
            Image(systemName: "folder.badge.plus")
                .font(.system(size: 30, weight: .light))
                .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
            Text("还没有创建项目")
                .font(.subheadline.weight(.semibold))
            Text("将电脑上的工作目录绑定为项目，便于按项目归类会话、远程浏览代码与发起专属任务。")
                .font(.caption)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button {
                activeSheet = .createProject
            } label: {
                Label("新建项目", systemImage: "plus")
                    .font(.system(size: 13.5, weight: .semibold))
            }
            .buttonStyle(.glassProminent)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
        .padding(.horizontal, 20)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(cardBorder, lineWidth: 0.7))
    }

    private var emptyHostView: some View {
        VStack(spacing: 14) {
            Image(systemName: "laptopcomputer")
                .font(.system(size: 38, weight: .light))
                .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
            Text("尚未连接电脑")
                .font(.title3.weight(.semibold))
            Text("请先在「设置」中配置并连接你的 Mac 主机。")
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Button("重新连接") {
                Task { await appState.connectActiveHost(forceNewGeneration: true) }
            }
            .buttonStyle(.glassProminent)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

// MARK: - 2. 项目详情页

struct ProjectDetailView: View {
    let project: ProjectSummary

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    private enum DetailSheet: Identifiable {
        case newConversation
        case fileBrowser
        case editProject

        var id: String {
            switch self {
            case .newConversation: return "newconv"
            case .fileBrowser: return "files"
            case .editProject: return "edit"
            }
        }
    }

    @State private var searchText = ""
    @State private var showArchivedConvs = false
    @State private var activeSheet: DetailSheet?
    @State private var renamingConversation: RemoteConversation?
    @State private var renameDraft = ""
    @State private var pendingDeleteConversation: RemoteConversation?
    @State private var showDeleteProjectConfirm = false
    @State private var newlyCreatedConversation: RemoteConversation?

    private var liveProject: ProjectSummary {
        if project.isGlobal {
            return appState.globalProjectSummary
        }
        return appState.project(for: project.id) ?? project
    }

    private var cardSurface: Color {
        LiquidGlassTheme.cardSurface(for: colorScheme)
    }

    private var cardBorder: Color {
        LiquidGlassTheme.cardBorder(for: colorScheme)
    }

    private var projectConversations: [RemoteConversation] {
        let base = appState.conversations.filter { conv in
            let matchesProject: Bool
            if liveProject.isGlobal {
                matchesProject = appState.isGlobalConversation(conv)
            } else {
                matchesProject = conv.metadata?.projectId == liveProject.id
            }
            guard matchesProject else { return false }
            return showArchivedConvs ? true : !conv.isArchived
        }
        let sorted = base.sorted { lhs, rhs in
            if lhs.runState.isActive != rhs.runState.isActive {
                return lhs.runState.isActive
            }
            if lhs.isPinned != rhs.isPinned { return lhs.isPinned }
            return (lhs.updatedDate ?? .distantPast) > (rhs.updatedDate ?? .distantPast)
        }
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return sorted }
        return sorted.filter { $0.displayTitle.localizedCaseInsensitiveContains(q) }
    }

    private var totalActiveCount: Int {
        let matching = appState.conversations.filter {
            liveProject.isGlobal ? appState.isGlobalConversation($0) : ($0.metadata?.projectId == liveProject.id)
        }
        return max(liveProject.activeConversationCount, matching.filter { !$0.isArchived }.count)
    }

    private var totalRunningCount: Int {
        let matching = appState.conversations.filter {
            liveProject.isGlobal ? appState.isGlobalConversation($0) : ($0.metadata?.projectId == liveProject.id)
        }
        return max(liveProject.runningConversationCount, matching.filter { $0.runState.isActive }.count)
    }

    var body: some View {
        List {
            Section {
                VStack(spacing: 12) {
                    projectHeaderCard
                    quickActionsBar
                }
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }

            Section {
                if projectConversations.isEmpty {
                    ContentUnavailableView {
                        Label(searchText.isEmpty ? "该项目暂无会话" : "未找到匹配会话", systemImage: "bubble.left")
                    } description: {
                        Text(searchText.isEmpty ? "点击上方「新建会话」即可在此项目上下文中开始任务。" : "尝试更换关键词或开启显示已归档会话。")
                    }
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(projectConversations) { conv in
                        NavigationLink(value: conv) {
                            WeChatStyleConversationRow(conversation: conv, showProjectBadge: false)
                        }
                        .listRowInsets(EdgeInsets(top: 12.5, leading: 15, bottom: 12.5, trailing: 14))
                        .listRowBackground(cardSurface)
                        .alignmentGuide(.listRowSeparatorLeading) { _ in 15 }
                        .swipeActions(edge: .leading, allowsFullSwipe: true) {
                            Button {
                                Task {
                                    await appState.updateConversationAnnotations(conversationId: conv.id, pinned: !conv.isPinned)
                                }
                            } label: {
                                Label(conv.isPinned ? "取消置顶" : "置顶", systemImage: conv.isPinned ? "pin.slash" : "pin")
                            }
                            .tint(LiquidGlassTheme.adaptiveAccentFill(for: colorScheme))
                        }
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            Button(role: .destructive) {
                                pendingDeleteConversation = conv
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                            Button {
                                Task {
                                    await appState.updateConversationAnnotations(conversationId: conv.id, archived: !conv.isArchived)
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
                            Button(conv.isArchived ? "取消归档" : "归档会话", systemImage: "archivebox") {
                                Task { await appState.updateConversationAnnotations(conversationId: conv.id, archived: !conv.isArchived) }
                            }
                            Divider()
                            Button("永久删除", systemImage: "trash", role: .destructive) {
                                pendingDeleteConversation = conv
                            }
                        }
                    }
                }
            } header: {
                HStack {
                    Text("项目会话 · \(projectConversations.count)")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(.secondary)
                    Spacer()
                    Button {
                        withAnimation(.snappy(duration: 0.2)) {
                            showArchivedConvs.toggle()
                        }
                    } label: {
                        Text(showArchivedConvs ? "隐藏已归档" : "含已归档")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                    }
                    .buttonStyle(.plain)
                }
                .textCase(nil)
            }
        }
        .listStyle(.insetGrouped)
        .listSectionSpacing(14)
        .contentMargins(.top, 8, for: .scrollContent)
        .scrollContentBackground(.hidden)
        .scrollEdgeEffectStyle(.soft, for: .all)
        .scrollDismissesKeyboard(.interactively)
        .background(AmbientCanvasBackground())
        .navigationTitle(liveProject.isGlobal ? "全局工作区" : liveProject.name)
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $searchText, prompt: "搜索此项目内的会话")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button("新建会话", systemImage: "square.and.pencil") {
                        activeSheet = .newConversation
                    }
                    if liveProject.hasExistingFolder {
                        Button("浏览项目文件", systemImage: "folder") {
                            activeSheet = .fileBrowser
                        }
                    }
                    if !liveProject.isGlobal {
                        Divider()
                        Button("编辑项目名称与目录", systemImage: "pencil") {
                            activeSheet = .editProject
                        }
                        Button(liveProject.archived ? "恢复项目" : "归档项目", systemImage: liveProject.archived ? "tray.and.arrow.up" : "archivebox") {
                            Task {
                                do {
                                    _ = try await appState.updateProject(projectId: liveProject.id, archived: !liveProject.archived)
                                } catch {
                                    appState.showBanner("操作失败：\(error.localizedDescription)")
                                }
                            }
                        }
                        Divider()
                        Button("移除项目记录", systemImage: "trash", role: .destructive) {
                            showDeleteProjectConfirm = true
                        }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
            }
        }
        .refreshable {
            async let p: Void = appState.refreshProjects(force: true, silent: true)
            async let c: Void = appState.refreshConversations(includeArchived: true, silent: true)
            _ = await (p, c)
        }
        .navigationDestination(item: $newlyCreatedConversation) { conv in
            NativeChatView(conversation: conv, embedsOwnNavigationChrome: true)
        }
        .sheet(item: $activeSheet) { sheet in
            switch sheet {
            case .newConversation:
                NewConversationSheet(initialProjectId: liveProject.isGlobal ? nil : liveProject.id) { created in
                    newlyCreatedConversation = created
                }
            case .fileBrowser:
                ProjectFileBrowserSheet(project: liveProject)
            case .editProject:
                ProjectEditorSheet(existing: liveProject)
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
                    let clean = renameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !clean.isEmpty {
                        Task {
                            await appState.updateConversationAnnotations(conversationId: target.id, title: clean)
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
            "移除项目「\(liveProject.name)」？",
            isPresented: $showDeleteProjectConfirm,
            titleVisibility: .visible
        ) {
            Button("确认移除", role: .destructive) {
                Task {
                    do {
                        try await appState.deleteProject(projectId: liveProject.id)
                        dismiss()
                    } catch {
                        appState.showBanner("移除失败：\(error.localizedDescription)")
                    }
                }
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("仅移除 Antigravity 项目记录，不会删除本地磁盘文件。")
        }
    }

    private var projectHeaderCard: some View {
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let metaAccent = LiquidGlassTheme.neutralMetaAccent(for: colorScheme)

        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .fill(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme))
                        .frame(width: 44, height: 44)
                    Image(systemName: liveProject.isGlobal ? "globe.asia.australia.fill" : "folder.fill")
                        .font(.system(size: 20, weight: .medium))
                        .foregroundStyle(accent)
                }

                VStack(alignment: .leading, spacing: 3) {
                    Text(liveProject.isGlobal ? "全局工作区" : liveProject.name)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(.primary)

                    if let branch = liveProject.primaryGitBranch, !branch.isEmpty {
                        HStack(spacing: 4) {
                            Image(systemName: "arrow.triangle.branch")
                                .font(.system(size: 10.5, weight: .semibold))
                            Text(branch)
                                .font(.system(size: 12, weight: .medium, design: .monospaced))
                                .lineLimit(1)
                                .truncationMode(.tail)
                        }
                        .foregroundStyle(metaAccent)
                    } else if liveProject.isGlobal {
                        Text("不绑定特定本地目录的通用会话空间")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }

                Spacer()
            }

            if !liveProject.folders.isEmpty {
                Divider()
                    .opacity(0.45)

                VStack(alignment: .leading, spacing: 8) {
                    ForEach(Array(liveProject.folders.enumerated()), id: \.element.id) { idx, folder in
                        if idx > 0 {
                            Divider()
                                .opacity(0.28)
                                .padding(.leading, 20)
                        }

                        HStack(spacing: 7) {
                            Image(systemName: folder.exists ? (folder.isGitRepo ? "externaldrive.badge.checkmark" : "folder") : "exclamationmark.triangle.fill")
                                .font(.system(size: 12))
                                .foregroundStyle(
                                    folder.exists
                                        ? (folder.isGitRepo ? LiquidGlassTheme.successText(for: colorScheme) : .secondary)
                                        : LiquidGlassTheme.warningText(for: colorScheme)
                                )
                                .frame(width: 14)

                            Text(folder.displayPath)
                                .font(.system(size: 12, design: .monospaced))
                                .foregroundStyle(folder.exists ? .primary : .secondary)
                                .lineLimit(1)
                                .truncationMode(.head)

                            Spacer(minLength: 6)

                            if !folder.exists {
                                StatusBadgePill(text: "目录缺失", tone: .warning)
                            } else if let br = folder.gitBranch, !br.isEmpty {
                                MaxWidthClampedLayout(maxWidth: 112) {
                                    Text(br)
                                        .font(.system(size: 10.5, weight: .medium, design: .monospaced))
                                        .foregroundStyle(metaAccent)
                                        .lineLimit(1)
                                        .truncationMode(.tail)
                                }
                            }
                        }
                    }
                }
            }

            Divider()
                .opacity(0.45)

            HStack(spacing: 12) {
                statMetric(title: "活跃会话", value: "\(totalActiveCount)")
                statMetric(
                    title: "进行中",
                    value: "\(totalRunningCount)",
                    showActiveDot: totalRunningCount > 0
                )
                statMetric(
                    title: "累计 Token",
                    value: liveProject.totalTokens > 0 ? TokenNumberFormatter.chinese(liveProject.totalTokens) : "—"
                )
            }
        }
        .padding(15)
        .background(cardSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(cardBorder, lineWidth: 0.7)
        )
    }

    private func statMetric(title: String, value: String, showActiveDot: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title)
                .font(.system(size: 11, weight: .medium))
                .foregroundStyle(.secondary)
            HStack(spacing: 5) {
                if showActiveDot {
                    Circle()
                        .fill(LiquidGlassTheme.onlineGreen)
                        .frame(width: 6.5, height: 6.5)
                }
                Text(value)
                    .font(.system(size: 16, weight: .semibold, design: .rounded).monospacedDigit())
                    .foregroundStyle(.primary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var quickActionsBar: some View {
        GlassEffectContainer(spacing: 10) {
            HStack(spacing: 10) {
                Button {
                    activeSheet = .newConversation
                } label: {
                    Label("新建会话", systemImage: "square.and.pencil")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(colorScheme == .dark ? Color(white: 0.08) : .white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 11)
                }
                .buttonStyle(.plain)
                .glassEffect(
                    appState.preferences.glassMaterial.swiftUIGlass
                        .tint(colorScheme == .dark ? Color(white: 0.88).opacity(0.92) : LiquidGlassTheme.brandBlue.opacity(0.85))
                        .interactive(),
                    in: .capsule
                )

                if !liveProject.isGlobal {
                    Button {
                        activeSheet = .fileBrowser
                    } label: {
                        Label("浏览文件", systemImage: "doc.text.magnifyingglass")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(liveProject.hasExistingFolder ? .primary : .tertiary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 11)
                    }
                    .buttonStyle(.plain)
                    .disabled(!liveProject.hasExistingFolder)
                    .glassEffect(appState.preferences.glassMaterial.swiftUIGlass.interactive(), in: .capsule)
                }
            }
        }
    }
}

// MARK: - 3. 新建 / 编辑项目弹窗

struct ProjectEditorSheet: View {
    let existing: ProjectSummary?
    var onSaved: ((ProjectSummary) -> Void)? = nil

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    @State private var name = ""
    @State private var folderPaths: [String] = []
    @State private var createDirectory = true
    @State private var showDirectoryPicker = false
    @State private var isSubmitting = false
    @State private var errorMessage: String?

    private var canSubmit: Bool {
        !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !isSubmitting
    }

    private var defaultPreviewPath: String? {
        let base = appState.defaultProjectDir.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !base.isEmpty else { return nil }
        if cleanName.isEmpty { return base }
        return (base as NSString).appendingPathComponent(cleanName)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("项目名称") {
                    TextField("例如 Anti Gravity Remote", text: $name)
                }

                Section {
                    if folderPaths.isEmpty {
                        Text("尚未选择电脑文件夹")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(folderPaths, id: \.self) { path in
                            HStack(spacing: 8) {
                                Image(systemName: "folder.fill")
                                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                Text(path)
                                    .font(.system(size: 12.5, design: .monospaced))
                                    .lineLimit(2)
                                    .truncationMode(.head)
                                Spacer(minLength: 4)
                                Button(role: .destructive) {
                                    folderPaths.removeAll { $0 == path }
                                } label: {
                                    Image(systemName: "minus.circle.fill")
                                        .foregroundStyle(LiquidGlassTheme.dangerText(for: colorScheme))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    Button {
                        showDirectoryPicker = true
                    } label: {
                        Label("浏览电脑文件夹并添加", systemImage: "folder.badge.plus")
                    }
                } header: {
                    Text("绑定工作区目录")
                } footer: {
                    if existing == nil && folderPaths.isEmpty && createDirectory, let preview = defaultPreviewPath {
                        Text("未手动选择目录时，将在默认目录自动创建：\(preview)")
                    } else {
                        Text("可绑定一个或多个 Mac 本地目录；移除项目记录不会删除本地磁盘文件。")
                    }
                }

                if existing == nil {
                    Section {
                        Toggle("若目录不存在则自动创建文件夹", isOn: $createDirectory)
                    }
                }

                if let errorMessage {
                    Section {
                        Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                            .font(.footnote)
                            .foregroundStyle(LiquidGlassTheme.dangerText(for: colorScheme))
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(AmbientCanvasBackground())
            .navigationTitle(existing == nil ? "新建项目" : "编辑项目")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        Task { await submit() }
                    } label: {
                        if isSubmitting {
                            ProgressView().controlSize(.small)
                        } else {
                            Text("保存").fontWeight(.semibold)
                        }
                    }
                    .disabled(!canSubmit)
                }
            }
            .sheet(isPresented: $showDirectoryPicker) {
                RemoteDirectoryPickerSheet(initialPath: folderPaths.last ?? (appState.defaultProjectDir.isEmpty ? nil : appState.defaultProjectDir)) { chosenPath in
                    if !folderPaths.contains(chosenPath) {
                        folderPaths.append(chosenPath)
                    }
                    if name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        let baseName = (chosenPath as NSString).lastPathComponent
                        if !baseName.isEmpty && baseName != "/" {
                            name = baseName
                        }
                    }
                }
            }
            .onAppear {
                if let existing {
                    name = existing.name
                    folderPaths = existing.folders.map(\.path)
                    createDirectory = false
                }
            }
        }
    }

    private func submit() async {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanName.isEmpty else { return }
        isSubmitting = true
        errorMessage = nil
        do {
            let saved: ProjectSummary
            if let existing {
                saved = try await appState.updateProject(
                    projectId: existing.id,
                    name: cleanName,
                    folderPaths: folderPaths,
                    archived: nil
                )
            } else {
                var targetFolders = folderPaths
                if targetFolders.isEmpty && createDirectory, let preview = defaultPreviewPath {
                    targetFolders = [preview]
                }
                saved = try await appState.createProject(
                    name: cleanName,
                    folderPaths: targetFolders,
                    createDirectory: createDirectory
                )
            }
            isSubmitting = false
            onSaved?(saved)
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
            isSubmitting = false
        }
    }
}

// MARK: - 4. 远程 Mac 文件夹选择器

struct RemoteDirectoryPickerSheet: View {
    let initialPath: String?
    let onSelect: (String) -> Void

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    @State private var browseResult: FsBrowseResponse?
    @State private var isLoading = true
    @State private var errorText: String?
    @State private var showHidden = false
    @State private var showMkdirAlert = false
    @State private var newDirName = ""
    @State private var isCreatingDir = false
    @State private var loadRequestSeq: Int = 0
    @State private var loadTask: Task<Void, Never>?

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                VStack(spacing: 0) {
                    if let roots = browseResult?.quickRoots, !roots.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(roots) { root in
                                    let active = browseResult?.currentPath == root.path
                                    Button {
                                        startLoad(path: root.path)
                                    } label: {
                                        Text(root.label)
                                            .font(.system(size: 12.5, weight: active ? .semibold : .medium))
                                            .foregroundStyle(
                                                active
                                                    ? (colorScheme == .dark ? Color(white: 0.08) : .white)
                                                    : .primary
                                            )
                                            .padding(.horizontal, 11.5)
                                            .padding(.vertical, 6)
                                            .background(
                                                active
                                                    ? (colorScheme == .dark ? Color(white: 0.88) : LiquidGlassTheme.brandBlue)
                                                    : LiquidGlassTheme.cardSurfaceNested(for: colorScheme),
                                                in: Capsule()
                                            )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 16)
                            .padding(.vertical, 9)
                        }
                        Divider().opacity(0.4)
                    }

                    if let res = browseResult {
                        DirectoryBreadcrumbBar(
                            currentPath: res.currentPath,
                            displayPath: res.displayPath,
                            parentPath: (res.parentPath?.isEmpty == false && res.parentPath != res.currentPath) ? res.parentPath : nil,
                            minRootPath: nil,
                            gitBranch: res.isGitRepo ? res.gitBranch : nil,
                            isTruncated: false,
                            onNavigate: { target in
                                startLoad(path: target)
                            }
                        )
                        Divider().opacity(0.4)
                    }

                    Group {
                        if isLoading {
                            ProgressView("正在浏览电脑目录…")
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                        } else if let errorText {
                            ContentUnavailableView {
                                Label("无法读取目录", systemImage: "exclamationmark.triangle")
                            } description: {
                                Text(errorText)
                            } actions: {
                                Button("重试") {
                                    startLoad(path: browseResult?.currentPath ?? initialPath)
                                }
                                .buttonStyle(.glassProminent)
                            }
                        } else if let entries = browseResult?.entries {
                            let dirs = entries.filter(\.isDir)
                            if dirs.isEmpty {
                                ContentUnavailableView(
                                    "此目录下暂无子文件夹",
                                    systemImage: "folder",
                                    description: Text("你可以直接点击下方「选择当前目录」，或点右上角新建文件夹。")
                                )
                            } else {
                                List {
                                    ForEach(dirs) { dir in
                                        Button {
                                            startLoad(path: dir.path)
                                        } label: {
                                            HStack(spacing: 10) {
                                                Image(systemName: "folder.fill")
                                                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                                Text(dir.name)
                                                    .foregroundStyle(.primary)
                                                    .lineLimit(1)
                                                Spacer()
                                                Image(systemName: "chevron.right")
                                                    .font(.caption.weight(.semibold))
                                                    .foregroundStyle(.tertiary)
                                            }
                                            .contentShape(Rectangle())
                                        }
                                        .buttonStyle(.plain)
                                        .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))
                                    }
                                }
                                .listStyle(.insetGrouped)
                                .contentMargins(.top, 8, for: .scrollContent)
                                .scrollContentBackground(.hidden)
                                .scrollEdgeEffectStyle(.soft, for: .all)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)

                    if let currentPath = browseResult?.currentPath, !currentPath.isEmpty {
                        Divider().opacity(0.4)
                        GlassEffectContainer {
                            Button {
                                onSelect(currentPath)
                                dismiss()
                            } label: {
                                Label("选择当前目录", systemImage: "checkmark.circle.fill")
                                    .font(.system(size: 15, weight: .semibold))
                                    .foregroundStyle(colorScheme == .dark ? Color(white: 0.08) : .white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12.5)
                            }
                            .buttonStyle(.plain)
                            .glassEffect(
                                appState.preferences.glassMaterial.swiftUIGlass
                                    .tint(colorScheme == .dark ? Color(white: 0.88).opacity(0.92) : LiquidGlassTheme.brandBlue.opacity(0.88))
                                    .interactive(),
                                in: .capsule
                            )
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                    }
                }
            }
            .navigationTitle("选择电脑文件夹")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        showHidden.toggle()
                        startLoad(path: browseResult?.currentPath ?? initialPath)
                    } label: {
                        Image(systemName: showHidden ? "eye.fill" : "eye.slash")
                    }
                    .accessibilityLabel(showHidden ? "隐藏点文件" : "显示隐藏文件夹")

                    Button {
                        newDirName = ""
                        showMkdirAlert = true
                    } label: {
                        Image(systemName: "folder.badge.plus")
                    }
                    .disabled(browseResult?.currentPath.isEmpty ?? true || isCreatingDir)
                    .accessibilityLabel("新建文件夹")
                }
            }
            .alert("新建文件夹", isPresented: $showMkdirAlert) {
                TextField("文件夹名称", text: $newDirName)
                Button("取消", role: .cancel) {}
                Button("创建") {
                    Task { await createFolder() }
                }
            } message: {
                Text("将在 \(browseResult?.displayPath ?? "当前目录") 下创建子文件夹。")
            }
            .task {
                await load(path: initialPath)
            }
            .onDisappear {
                loadTask?.cancel()
                loadTask = nil
            }
        }
    }

    private func startLoad(path: String?) {
        loadTask?.cancel()
        loadTask = Task {
            await load(path: path)
        }
    }

    private func load(path: String?) async {
        loadRequestSeq &+= 1
        let seq = loadRequestSeq
        let requestedHidden = showHidden
        isLoading = true
        errorText = nil
        do {
            let result = try await appState.browseRemoteDirectory(path: path, dirsOnly: true, showHidden: requestedHidden)
            guard !Task.isCancelled && loadRequestSeq == seq else { return }
            browseResult = result
            isLoading = false
        } catch is CancellationError {
            return
        } catch {
            guard !Task.isCancelled && loadRequestSeq == seq else { return }
            errorText = error.localizedDescription
            isLoading = false
        }
    }

    private func createFolder() async {
        let clean = newDirName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty, let parent = browseResult?.currentPath, !parent.isEmpty else { return }
        isCreatingDir = true
        do {
            let created = try await appState.createRemoteDirectory(parentPath: parent, name: clean)
            await load(path: created.path)
        } catch {
            errorText = "创建文件夹失败：\(error.localizedDescription)"
        }
        isCreatingDir = false
    }
}

// MARK: - 5. 项目文件浏览器（支持点击直接复用 FilePreviewSheet / MediaLightboxSheet）

struct ProjectFileBrowserSheet: View {
    let projectTitle: String
    let rootFolders: [ProjectFolderItem]

    init(project: ProjectSummary) {
        self.projectTitle = project.name
        self.rootFolders = project.folders.filter(\.exists)
    }

    init(projectTitle: String, rootFolders: [ProjectFolderItem]) {
        self.projectTitle = projectTitle
        self.rootFolders = rootFolders
    }

    private enum BrowserPreviewSheet: Identifiable {
        case file(FilePreviewTarget)
        case media(MediaLightboxTarget)

        var id: String {
            switch self {
            case .file(let t): return "file-\(t.id)"
            case .media(let m): return "media-\(m.id.uuidString)"
            }
        }
    }

    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    @State private var selectedRootPath: String = ""
    @State private var browseResult: FsBrowseResponse?
    @State private var isLoading = true
    @State private var errorText: String?
    @State private var showHidden = false
    @State private var filterText = ""
    @State private var previewSheet: BrowserPreviewSheet?
    @State private var loadRequestSeq: Int = 0
    @State private var loadTask: Task<Void, Never>?

    private var filteredEntries: [FsBrowseEntry] {
        let list = browseResult?.entries ?? []
        let sorted = list.sorted { lhs, rhs in
            if lhs.isDir != rhs.isDir { return lhs.isDir }
            return lhs.name.localizedStandardCompare(rhs.name) == .orderedAscending
        }
        let q = filterText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return sorted }
        return sorted.filter { $0.name.localizedCaseInsensitiveContains(q) }
    }

    private var canNavigateUp: Bool {
        guard let res = browseResult, let parent = res.parentPath, !parent.isEmpty, parent != res.currentPath else {
            return false
        }
        if !selectedRootPath.isEmpty && res.currentPath == selectedRootPath {
            return false
        }
        return true
    }

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                VStack(spacing: 0) {
                    if rootFolders.count > 1 {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(rootFolders) { folder in
                                    let active = selectedRootPath == folder.path
                                    let label = (folder.path as NSString).lastPathComponent
                                    Button {
                                        guard selectedRootPath != folder.path else { return }
                                        selectedRootPath = folder.path
                                        startLoad(path: folder.path)
                                    } label: {
                                        HStack(spacing: 4) {
                                            Image(systemName: "folder.fill")
                                                .font(.system(size: 11))
                                            Text(label.isEmpty ? folder.displayPath : label)
                                                .font(.system(size: 12.5, weight: active ? .semibold : .medium))
                                                .lineLimit(1)
                                        }
                                        .foregroundStyle(
                                            active
                                                ? (colorScheme == .dark ? Color(white: 0.08) : .white)
                                                : .primary
                                        )
                                        .padding(.horizontal, 11.5)
                                        .padding(.vertical, 6)
                                        .background(
                                            active
                                                ? (colorScheme == .dark ? Color(white: 0.88) : LiquidGlassTheme.brandBlue)
                                                : LiquidGlassTheme.cardSurfaceNested(for: colorScheme),
                                            in: Capsule()
                                        )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 16)
                            .padding(.vertical, 8)
                        }
                        Divider().opacity(0.4)
                    }

                    if let res = browseResult {
                        DirectoryBreadcrumbBar(
                            currentPath: res.currentPath,
                            displayPath: res.displayPath,
                            parentPath: canNavigateUp ? res.parentPath : nil,
                            minRootPath: selectedRootPath.isEmpty ? nil : selectedRootPath,
                            gitBranch: res.isGitRepo ? res.gitBranch : nil,
                            isTruncated: res.truncated,
                            onNavigate: { target in
                                filterText = ""
                                startLoad(path: target)
                            }
                        )
                        Divider().opacity(0.4)
                    }

                    Group {
                        if rootFolders.isEmpty {
                            ContentUnavailableView(
                                "暂无可浏览的项目目录",
                                systemImage: "folder.badge.questionmark",
                                description: Text("请先在项目编辑中绑定一个存在于电脑磁盘的文件夹。")
                            )
                        } else if isLoading {
                            ProgressView("正在读取项目目录…")
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                        } else if let errorText {
                            ContentUnavailableView {
                                Label("读取目录失败", systemImage: "exclamationmark.triangle")
                            } description: {
                                Text(errorText)
                            } actions: {
                                Button("重试") {
                                    startLoad(path: browseResult?.currentPath ?? selectedRootPath)
                                }
                                .buttonStyle(.glassProminent)
                            }
                        } else if filteredEntries.isEmpty {
                            ContentUnavailableView(
                                filterText.isEmpty ? "空目录" : "未找到匹配文件",
                                systemImage: "doc"
                            )
                        } else {
                            List {
                                ForEach(filteredEntries) { entry in
                                    Button {
                                        handleTap(entry)
                                    } label: {
                                        HStack(spacing: 10) {
                                            if entry.isDir {
                                                Image(systemName: "folder.fill")
                                                    .font(.system(size: 16))
                                                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                                    .frame(width: 20)
                                            } else {
                                                FileTypeMicroIcon(fileName: entry.name, size: 17)
                                                    .frame(width: 20)
                                            }

                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(entry.name)
                                                    .font(.system(size: 14.5, weight: entry.isDir ? .medium : .regular))
                                                    .foregroundStyle(.primary)
                                                    .lineLimit(1)

                                                if !entry.isDir {
                                                    Text(ByteCountFormatter.string(fromByteCount: Int64(entry.sizeBytes), countStyle: .file))
                                                        .font(.system(size: 11))
                                                        .foregroundStyle(.tertiary)
                                                }
                                            }

                                            Spacer(minLength: 6)

                                            Image(systemName: "chevron.right")
                                                .font(.caption.weight(.semibold))
                                                .foregroundStyle(.tertiary)
                                        }
                                        .contentShape(Rectangle())
                                    }
                                    .buttonStyle(.plain)
                                    .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))
                                }
                            }
                            .listStyle(.insetGrouped)
                            .contentMargins(.top, 8, for: .scrollContent)
                            .scrollContentBackground(.hidden)
                            .scrollEdgeEffectStyle(.soft, for: .all)
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .navigationTitle(projectTitle)
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $filterText, prompt: "筛选当前目录文件")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        showHidden.toggle()
                        startLoad(path: browseResult?.currentPath ?? selectedRootPath)
                    } label: {
                        Image(systemName: showHidden ? "eye.fill" : "eye.slash")
                    }
                    .accessibilityLabel(showHidden ? "隐藏点文件" : "显示隐藏文件")

                    Button {
                        startLoad(path: browseResult?.currentPath ?? selectedRootPath)
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                }
            }
            .sheet(item: $previewSheet) { item in
                switch item {
                case .file(let target):
                    FilePreviewSheet(target: target)
                case .media(let target):
                    MediaLightboxSheet(target: target)
                }
            }
            .task {
                if let first = rootFolders.first?.path, !first.isEmpty {
                    selectedRootPath = first
                    await load(path: first)
                } else {
                    isLoading = false
                }
            }
            .onDisappear {
                loadTask?.cancel()
                loadTask = nil
            }
        }
    }

    private func handleTap(_ entry: FsBrowseEntry) {
        if entry.isDir {
            filterText = ""
            startLoad(path: entry.path)
            return
        }
        let ext = (entry.name as NSString).pathExtension.lowercased()
        let isImage = ["png", "jpg", "jpeg", "gif", "webp", "heic"].contains(ext)
        if isImage {
            previewSheet = .media(MediaLightboxTarget(uri: entry.uri, title: entry.name))
        } else {
            previewSheet = .file(
                FilePreviewTarget(
                    uri: entry.uri,
                    displayName: entry.name,
                    startLine: nil,
                    endLine: nil
                )
            )
        }
    }

    private func startLoad(path: String) {
        loadTask?.cancel()
        loadTask = Task {
            await load(path: path)
        }
    }

    private func load(path: String) async {
        loadRequestSeq &+= 1
        let seq = loadRequestSeq
        let requestedHidden = showHidden
        isLoading = true
        errorText = nil
        do {
            let result = try await appState.browseRemoteDirectory(path: path, dirsOnly: false, showHidden: requestedHidden)
            guard !Task.isCancelled && loadRequestSeq == seq else { return }
            browseResult = result
            isLoading = false
        } catch is CancellationError {
            return
        } catch {
            guard !Task.isCancelled && loadRequestSeq == seq else { return }
            errorText = error.localizedDescription
            isLoading = false
        }
    }
}

private struct MaxWidthClampedLayout: Layout {
    let maxWidth: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        let clampedWidth = proposal.width.map { min($0, maxWidth) } ?? maxWidth
        return child.sizeThatFits(ProposedViewSize(width: clampedWidth, height: proposal.height))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let child = subviews.first else { return }
        child.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }
}

private struct PathBreadcrumbSegment: Identifiable, Equatable {
    let title: String
    let path: String

    var id: String { path }
}

private struct DirectoryBreadcrumbBar: View {
    let currentPath: String
    let displayPath: String
    let parentPath: String?
    let minRootPath: String?
    let gitBranch: String?
    let isTruncated: Bool
    let onNavigate: (String) -> Void

    @Environment(\.colorScheme) private var colorScheme

    private var segments: [PathBreadcrumbSegment] {
        Self.buildSegments(currentPath: currentPath, displayPath: displayPath, minRootPath: minRootPath)
    }

    private var cleanGitBranch: String? {
        guard let branch = gitBranch?.trimmingCharacters(in: .whitespacesAndNewlines), !branch.isEmpty else {
            return nil
        }
        return branch
    }

    var body: some View {
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let metaAccent = LiquidGlassTheme.neutralMetaAccent(for: colorScheme)
        let nestedSurface = LiquidGlassTheme.cardSurfaceNested(for: colorScheme)

        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                if let parent = parentPath, !parent.isEmpty {
                    Button {
                        onNavigate(parent)
                    } label: {
                        Image(systemName: "arrow.up")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(accent)
                            .frame(width: 34, height: 34)
                            .background(nestedSurface, in: Circle())
                            .overlay(
                                Circle()
                                    .strokeBorder(LiquidGlassTheme.cardBorder(for: colorScheme), lineWidth: 0.6)
                            )
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("返回上级目录")
                }

                ScrollViewReader { proxy in
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 4) {
                            ForEach(Array(segments.enumerated()), id: \.element.id) { idx, segment in
                                let isCurrent = idx == segments.count - 1
                                if idx > 0 {
                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 9, weight: .semibold))
                                        .foregroundStyle(.tertiary)
                                }

                                Button {
                                    guard !isCurrent else { return }
                                    onNavigate(segment.path)
                                } label: {
                                    Text(segment.title)
                                        .font(.system(size: 12, weight: isCurrent ? .semibold : .medium, design: .monospaced))
                                        .foregroundStyle(isCurrent ? accent : .secondary)
                                        .lineLimit(1)
                                        .padding(.horizontal, 9)
                                        .padding(.vertical, 5)
                                        .background(
                                            isCurrent
                                                ? LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme)
                                                : nestedSurface,
                                            in: Capsule()
                                        )
                                        .contentShape(Capsule())
                                }
                                .buttonStyle(.plain)
                                .disabled(isCurrent)
                                .id(segment.id)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                    .onAppear {
                        if let lastId = segments.last?.id {
                            proxy.scrollTo(lastId, anchor: .trailing)
                        }
                    }
                    .onChange(of: currentPath) { _, _ in
                        if let lastId = segments.last?.id {
                            withAnimation(.snappy(duration: 0.2)) {
                                proxy.scrollTo(lastId, anchor: .trailing)
                            }
                        }
                    }
                }
            }

            if cleanGitBranch != nil || isTruncated {
                HStack(spacing: 8) {
                    if let branch = cleanGitBranch {
                        MaxWidthClampedLayout(maxWidth: 180) {
                            HStack(spacing: 3.5) {
                                Image(systemName: "arrow.triangle.branch")
                                    .font(.system(size: 10, weight: .semibold))
                                Text(branch)
                                    .font(.system(size: 11, weight: .medium, design: .monospaced))
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                            }
                            .foregroundStyle(metaAccent)
                            .padding(.horizontal, 7.5)
                            .padding(.vertical, 2.5)
                            .background(nestedSurface, in: Capsule())
                        }
                    }

                    Spacer(minLength: 4)

                    if isTruncated {
                        StatusBadgePill(text: "已截断", tone: .neutral)
                    }
                }
                .padding(.leading, parentPath != nil ? 42 : 0)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
    }

    private static func normalize(_ path: String) -> String {
        var result = path.trimmingCharacters(in: .whitespacesAndNewlines)
        while result.count > 1 && result.hasSuffix("/") {
            result.removeLast()
        }
        return result.isEmpty ? "/" : result
    }

    private static func segmentTitle(for path: String) -> String {
        if path == "/" { return "/" }
        let last = (path as NSString).lastPathComponent
        return last.isEmpty ? path : last
    }

    private static func buildSegments(
        currentPath: String,
        displayPath: String,
        minRootPath: String?
    ) -> [PathBreadcrumbSegment] {
        let cur = normalize(currentPath)

        if let rawRoot = minRootPath, !rawRoot.isEmpty {
            let root = normalize(rawRoot)
            let prefix = root == "/" ? "/" : root + "/"
            if cur == root {
                return [PathBreadcrumbSegment(title: segmentTitle(for: root), path: root)]
            }
            if cur.hasPrefix(prefix) {
                var items = [PathBreadcrumbSegment(title: segmentTitle(for: root), path: root)]
                let relative = String(cur.dropFirst(prefix.count))
                var running = root
                for part in relative.split(separator: "/") {
                    let name = String(part)
                    running = running == "/" ? "/\(name)" : "\(running)/\(name)"
                    items.append(PathBreadcrumbSegment(title: name, path: running))
                }
                return items
            }
        }

        let cleanDisplay = displayPath.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleanDisplay == "~" {
            return [PathBreadcrumbSegment(title: "~", path: cur)]
        }
        if cleanDisplay.hasPrefix("~/") {
            let suffix = normalize(String(cleanDisplay.dropFirst(1)))
            if cur.hasSuffix(suffix) {
                let home = normalize(String(cur.dropLast(suffix.count)))
                var items = [PathBreadcrumbSegment(title: "~", path: home)]
                var running = home
                for part in suffix.split(separator: "/") {
                    let name = String(part)
                    running = running == "/" ? "/\(name)" : "\(running)/\(name)"
                    items.append(PathBreadcrumbSegment(title: name, path: running))
                }
                return items
            }
        }

        if cur == "/" {
            return [PathBreadcrumbSegment(title: "/", path: "/")]
        }

        var items = [PathBreadcrumbSegment(title: "/", path: "/")]
        var running = ""
        for part in cur.split(separator: "/") {
            let name = String(part)
            running += "/\(name)"
            items.append(PathBreadcrumbSegment(title: name, path: running))
        }
        return items
    }
}

private enum ProjectTimeFormatter {
    static func short(_ date: Date) -> String {
        let cal = Calendar.current
        if cal.isDateInToday(date) {
            return date.formatted(date: .omitted, time: .shortened)
        } else if cal.isDateInYesterday(date) {
            return "昨天"
        } else {
            return date.formatted(.dateTime.month(.defaultDigits).day(.defaultDigits))
        }
    }
}
