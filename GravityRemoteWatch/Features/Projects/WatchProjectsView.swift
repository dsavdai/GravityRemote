import SwiftUI

/// 手表项目工作区列表：置顶全局工作区 + 活跃项目（Git 分支 / 进行中 / Token）
struct WatchProjectsView: View {
    @Environment(WatchAppState.self) private var appState

    private var globalProject: ProjectSummary? {
        appState.projects.first(where: { $0.isGlobal })
    }

    private var userProjects: [ProjectSummary] {
        appState.projects.filter { !$0.isGlobal && !$0.archived }
    }

    var body: some View {
        List {
            if appState.projects.isEmpty {
                WatchStatusPlaceholderCard(
                    symbol: "folder.badge.questionmark",
                    title: "暂无项目",
                    subtitle: appState.health.isConnected ? "请刷新同步桌面端工作区项目" : "请先连接桌面主机",
                    actionTitle: "刷新项目"
                ) {
                    Task { await appState.refreshProjects() }
                }
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
            } else {
                if let global = globalProject {
                    Section("默认空间") {
                        NavigationLink {
                            WatchProjectDetailView(project: global)
                        } label: {
                            projectRow(global)
                        }
                    }
                }

                if !userProjects.isEmpty {
                    Section("我的项目 (\(userProjects.count))") {
                        ForEach(userProjects) { project in
                            NavigationLink {
                                WatchProjectDetailView(project: project)
                            } label: {
                                projectRow(project)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("项目")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    WatchHaptics.tap()
                    Task { await appState.refreshProjects() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(.white)
                }
            }
        }
    }

    private func projectRow(_ project: ProjectSummary) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 5) {
                Image(systemName: project.isGlobal ? "globe" : "folder.fill")
                    .font(.system(size: 11.5))
                    .foregroundStyle(project.isGlobal ? WatchTheme.brandCyan : WatchTheme.brandBlue)

                Text(project.name)
                    .font(.system(size: 13, weight: .semibold))
                    .lineLimit(1)

                Spacer(minLength: 2)

                if project.runningConversationCount > 0 {
                    HStack(spacing: 3) {
                        WatchLiveStatusDot(color: WatchTheme.onlineGreen, isPulsing: true, size: 5.5)
                        Text("\(project.runningConversationCount)")
                            .font(.system(size: 10, weight: .bold, design: .rounded))
                            .foregroundStyle(WatchTheme.onlineGreen)
                    }
                }
            }

            HStack(spacing: 5) {
                if let branch = project.folders.first(where: { $0.gitBranch?.isEmpty == false })?.gitBranch {
                    Label(branch, systemImage: "arrow.triangle.branch")
                        .font(.system(size: 9.5, design: .monospaced))
                        .foregroundStyle(WatchTheme.brandCyan)
                        .lineLimit(1)
                }
                Spacer(minLength: 2)
                Text("\(project.activeConversationCount) 会话")
                    .font(.system(size: 9.5, design: .rounded))
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 2)
    }
}
