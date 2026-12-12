import SwiftUI

enum WatchConversationFilter: String, CaseIterable, Identifiable {
    case all = "全部"
    case running = "进行中"
    case pinned = "置顶"
    case starred = "星标"

    var id: String { rawValue }
}

/// 手表会话列表页：大触控筛选胶囊 + 微信式高对比对话行 + 滑动快捷操作 + 按需分页
struct WatchConversationsView: View {
    @Environment(WatchAppState.self) private var appState

    @State private var filter: WatchConversationFilter = .all
    @State private var showNewChat = false
    @State private var createdConversation: RemoteConversation?
    @State private var pendingDelete: RemoteConversation?

    private var filtered: [RemoteConversation] {
        let base: [RemoteConversation]
        switch filter {
        case .all:
            base = appState.conversations
        case .running:
            base = appState.runningConversations
        case .pinned:
            base = appState.conversations.filter { $0.isPinned }
        case .starred:
            base = appState.conversations.filter { $0.isStarred }
        }
        return base.sorted { lhs, rhs in
            let lRun = appState.isConversationRunning(lhs.id)
            let rRun = appState.isConversationRunning(rhs.id)
            if lRun != rRun { return lRun }
            if lhs.isPinned != rhs.isPinned { return lhs.isPinned }
            return (lhs.updatedDate ?? .distantPast) > (rhs.updatedDate ?? .distantPast)
        }
    }

    var body: some View {
        List {
            // 筛选胶囊条
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 5) {
                        ForEach(WatchConversationFilter.allCases) { item in
                            let selected = filter == item
                            let badgeCount = item == .running ? appState.runningCount : 0
                            Button {
                                WatchHaptics.tap()
                                withAnimation(.snappy(duration: 0.2)) {
                                    filter = item
                                }
                            } label: {
                                HStack(spacing: 3) {
                                    Text(item.rawValue)
                                        .font(.system(size: 11, weight: selected ? .bold : .medium))
                                    if badgeCount > 0 {
                                        Text("\(badgeCount)")
                                            .font(.system(size: 9.5, weight: .bold, design: .rounded))
                                            .monospacedDigit()
                                            .padding(.horizontal, 4)
                                            .padding(.vertical, 1)
                                            .background(selected ? Color.white.opacity(0.24) : WatchTheme.onlineGreen.opacity(0.25), in: Capsule())
                                    }
                                }
                                .foregroundStyle(selected ? .white : .secondary)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 5)
                                .background(
                                    Capsule()
                                        .fill(selected ? WatchTheme.brandBlue : Color.white.opacity(0.10))
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 2)
                }
                .listRowInsets(EdgeInsets(top: 2, leading: 2, bottom: 2, trailing: 2))
                .listRowBackground(Color.clear)
            }

            if filtered.isEmpty {
                Section {
                    WatchStatusPlaceholderCard(
                        symbol: filter == .running ? "sparkles" : "bubble.left.and.bubble.right",
                        title: filter == .running ? "暂无进行中任务" : "暂无会话",
                        subtitle: appState.health.isConnected ? "轻点右上角 + 语音发起新对话" : "请先连接桌面主机",
                        actionTitle: appState.health.isConnected ? "新建对话" : "重连主机"
                    ) {
                        if appState.health.isConnected {
                            showNewChat = true
                        } else {
                            Task { await appState.connectActiveHost() }
                        }
                    }
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                }
            } else {
                Section {
                    ForEach(filtered) { conv in
                        NavigationLink {
                            WatchChatView(conversation: conv)
                        } label: {
                            WatchConversationRowView(
                                conversation: conv,
                                isRunning: appState.isConversationRunning(conv.id),
                                projectName: projectTitle(for: conv)
                            )
                        }
                        .swipeActions(edge: .leading, allowsFullSwipe: true) {
                            Button {
                                Task { await appState.togglePin(conv) }
                            } label: {
                                Label(conv.isPinned ? "取消置顶" : "置顶", systemImage: "pin.fill")
                            }
                            .tint(WatchTheme.brandBlue)

                            Button {
                                Task { await appState.toggleStar(conv) }
                            } label: {
                                Label(conv.isStarred ? "取消星标" : "星标", systemImage: "star.fill")
                            }
                            .tint(WatchTheme.warningAmber)
                        }
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            Button(role: .destructive) {
                                pendingDelete = conv
                            } label: {
                                Label("删除", systemImage: "trash")
                            }

                            Button {
                                Task { await appState.archiveConversation(conv) }
                            } label: {
                                Label("归档", systemImage: "archivebox")
                            }
                            .tint(.gray)
                        }
                    }

                    if filter == .all && appState.nextConversationsPageToken != nil {
                        Button {
                            Task { await appState.refreshConversations(reset: false) }
                        } label: {
                            HStack {
                                Spacer()
                                if appState.isLoadingMoreConversations {
                                    ProgressView().controlSize(.mini)
                                } else {
                                    Text("加载更多历史会话")
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundStyle(WatchTheme.brandBlue)
                                }
                                Spacer()
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("会话")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    WatchHaptics.tap()
                    showNewChat = true
                } label: {
                    Image(systemName: "plus")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(.white)
                }
                .tint(WatchTheme.brandBlue)
                .disabled(!appState.health.isConnected)
            }
        }
        .navigationDestination(item: $createdConversation) { conv in
            WatchChatView(conversation: conv)
        }
        .sheet(isPresented: $showNewChat) {
            WatchNewConversationSheet { created in
                showNewChat = false
                createdConversation = created
            }
            .environment(appState)
        }
        .confirmationDialog(
            "删除此会话？",
            isPresented: Binding(
                get: { pendingDelete != nil },
                set: { if !$0 { pendingDelete = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button("确认删除", role: .destructive) {
                if let target = pendingDelete {
                    pendingDelete = nil
                    Task { await appState.deleteConversation(target) }
                }
            }
            Button("取消", role: .cancel) {
                pendingDelete = nil
            }
        }
    }

    private func projectTitle(for conv: RemoteConversation) -> String? {
        guard let pid = conv.metadata?.projectId, !pid.isEmpty else { return nil }
        if let found = appState.projects.first(where: { $0.id == pid }) {
            return found.name
        }
        let fallback = conv.projectDisplayName
        return fallback == "全局工作区" ? nil : fallback
    }
}

/// 高对比手表会话行
struct WatchConversationRowView: View {
    let conversation: RemoteConversation
    let isRunning: Bool
    let projectName: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(alignment: .center, spacing: 5) {
                if isRunning {
                    WatchLiveStatusDot(color: WatchTheme.onlineGreen, isPulsing: true, size: 6)
                } else if conversation.isPinned {
                    Image(systemName: "pin.fill")
                        .font(.system(size: 9))
                        .foregroundStyle(WatchTheme.brandBlue)
                } else if conversation.isStarred {
                    Image(systemName: "star.fill")
                        .font(.system(size: 9))
                        .foregroundStyle(WatchTheme.warningAmber)
                }

                Text(conversation.displayTitle)
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(.primary)
                    .lineLimit(2)
            }

            if let preview = conversation.state?.summary, !preview.isEmpty {
                Text(preview)
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }

            HStack(spacing: 5) {
                if let projectName, !projectName.isEmpty {
                    Text(projectName)
                        .font(.system(size: 9.5, weight: .medium))
                        .foregroundStyle(WatchTheme.brandCyan)
                        .lineLimit(1)
                }
                Spacer(minLength: 2)
                Text(Self.shortRelativeDate(conversation.updatedDate))
                    .font(.system(size: 9.5, design: .rounded))
                    .foregroundStyle(.tertiary)
                    .lineLimit(1)
            }
        }
        .padding(.vertical, 2)
    }

    private static func shortRelativeDate(_ date: Date?) -> String {
        guard let date else { return "" }
        let sec = Int(Date().timeIntervalSince(date))
        if sec < 60 { return "刚刚" }
        if sec < 3600 { return "\(sec / 60)分钟前" }
        if sec < 86400 { return "\(sec / 3600)小时前" }
        if sec < 86400 * 7 { return "\(sec / 86400)天前" }
        return date.formatted(.dateTime.month(.defaultDigits).day(.defaultDigits))
    }
}
