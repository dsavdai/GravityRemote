import SwiftUI

/// 手表项目详情页：Git 分支 / 统计 + 快捷发起对话 & 浏览项目文件 + 项目内会话列表
struct WatchProjectDetailView: View {
    let project: ProjectSummary

    @Environment(WatchAppState.self) private var appState
    @State private var showNewChat = false
    @State private var showFileBrowser = false
    @State private var createdConversation: RemoteConversation?

    private var projectConversations: [RemoteConversation] {
        appState.conversations.filter { conv in
            let pid = conv.metadata?.projectId
            if project.isGlobal {
                return pid == nil || pid?.isEmpty == true || pid == project.id
            }
            return pid == project.id
        }
    }

    var body: some View {
        List {
            // 1. 项目概览卡 + 快捷双按钮
            Section {
                VStack(alignment: .leading, spacing: 6) {
                    if let path = project.primaryPath, !path.isEmpty {
                        Text(path)
                            .font(.system(size: 10, design: .monospaced))
                            .foregroundStyle(.secondary)
                            .lineLimit(2)
                            .truncationMode(.head)
                    }

                    HStack(spacing: 8) {
                        if let branch = project.folders.first(where: { $0.gitBranch?.isEmpty == false })?.gitBranch {
                            Label(branch, systemImage: "arrow.triangle.branch")
                                .font(.system(size: 10.5, weight: .semibold, design: .monospaced))
                                .foregroundStyle(WatchTheme.brandCyan)
                                .lineLimit(1)
                        }
                        Spacer()
                        Text(TokenNumberFormatter.chinese(project.totalTokens))
                            .font(.system(size: 10.5, weight: .bold, design: .rounded))
                            .foregroundStyle(.secondary)
                    }

                    HStack(spacing: 6) {
                        Button {
                            WatchHaptics.tap()
                            showNewChat = true
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "plus.bubble.fill")
                                    .font(.system(size: 10.5))
                                Text("新对话")
                                    .font(.system(size: 11.5, weight: .semibold))
                            }
                            .foregroundStyle(.white)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 7)
                            .background(WatchTheme.brandBlue, in: Capsule())
                        }
                        .buttonStyle(.plain)

                        if let rootPath = project.primaryPath, !rootPath.isEmpty {
                            Button {
                                WatchHaptics.tap()
                                showFileBrowser = true
                            } label: {
                                HStack(spacing: 4) {
                                    Image(systemName: "doc.text.magnifyingglass")
                                        .font(.system(size: 10.5))
                                    Text("文件")
                                        .font(.system(size: 11.5, weight: .semibold))
                                }
                                .foregroundStyle(.primary)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 7)
                                .background(Color.white.opacity(0.12), in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.top, 2)
                }
                .watchCard(cornerRadius: 13, padding: 9)
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
            }

            // 2. 项目关联会话
            Section("项目会话 (\(projectConversations.count))") {
                if projectConversations.isEmpty {
                    Text("该项目下暂无会话")
                        .font(.system(size: 11.5))
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(projectConversations) { conv in
                        NavigationLink {
                            WatchChatView(conversation: conv)
                        } label: {
                            WatchConversationRowView(
                                conversation: conv,
                                isRunning: appState.isConversationRunning(conv.id),
                                projectName: nil
                            )
                        }
                    }
                }
            }
        }
        .navigationTitle(project.name)
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(item: $createdConversation) { conv in
            WatchChatView(conversation: conv)
        }
        .sheet(isPresented: $showNewChat) {
            WatchNewConversationSheet(preselectedProjectId: project.isGlobal ? nil : project.id) { created in
                showNewChat = false
                createdConversation = created
            }
            .environment(appState)
        }
        .sheet(isPresented: $showFileBrowser) {
            if let root = project.primaryPath {
                WatchProjectFileBrowserView(rootPath: root, projectName: project.name)
                    .environment(appState)
            }
        }
    }
}
