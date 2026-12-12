import SwiftUI

/// 点击工作台顶部动态胶囊推入的独立页面：按主次优先级分层展示「待决策 → 未查看新汇报 → 正在运行 → 后台待命」
struct RunningConversationsView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme

    private var decisionConversations: [RemoteConversation] {
        appState.attentionConversations.filter(\.needsDecision)
    }

    private var unreadConversations: [RemoteConversation] {
        let decisionIds = Set(decisionConversations.map(\.id))
        return appState.attentionConversations.filter { !$0.needsDecision && !decisionIds.contains($0.id) }
    }

    private var runningOnlyConversations: [RemoteConversation] {
        let seenAttention = Set(appState.attentionConversations.map(\.id))
        let studioRunningItems = appState.studioOverview?.runningItems ?? []
        let runningIds = Set(studioRunningItems.map(\.id))
        let matched = appState.conversations
            .filter { conv in
                !conv.isArchived
                    && !seenAttention.contains(conv.id)
                    && (conv.runState.isActive || runningIds.contains(conv.id))
            }
            .sorted { ($0.updatedDate ?? .distantPast) > ($1.updatedDate ?? .distantPast) }
        let matchedIds = Set(matched.map(\.id))
        let extraFromStudio = studioRunningItems
            .filter { !seenAttention.contains($0.id) && !matchedIds.contains($0.id) }
            .map { item in
                RemoteConversation(
                    id: item.id,
                    metadata: nil,
                    annotations: ConversationAnnotations(title: item.title),
                    state: ConversationState(summary: "任务执行中", runState: .running, updateTime: nil, activityMode: .running)
                )
            }
        return matched + extraFromStudio
    }

    private var standbyOnlyConversations: [RemoteConversation] {
        let takenIds = Set(
            decisionConversations.map(\.id)
                + unreadConversations.map(\.id)
                + runningOnlyConversations.map(\.id)
        )
        return appState.standbyConversations.filter { !takenIds.contains($0.id) }
    }

    private var isAllEmpty: Bool {
        decisionConversations.isEmpty
            && unreadConversations.isEmpty
            && runningOnlyConversations.isEmpty
            && standbyOnlyConversations.isEmpty
    }

    var body: some View {
        ZStack {
            AmbientCanvasBackground()

            if isAllEmpty {
                ContentUnavailableView {
                    Label("暂无活跃或待查看会话", systemImage: "checkmark.circle")
                } description: {
                    Text("当前电脑上所有会话均已查看并处于空闲就绪状态。")
                }
            } else {
                List {
                    if !decisionConversations.isEmpty {
                        sectionBlock(
                            title: "等待你的决策",
                            count: decisionConversations.count,
                            tint: LiquidGlassTheme.infoText(for: colorScheme),
                            items: decisionConversations
                        )
                    }

                    if !unreadConversations.isEmpty {
                        sectionBlock(
                            title: "未查看的新汇报",
                            count: unreadConversations.count,
                            tint: LiquidGlassTheme.infoText(for: colorScheme),
                            items: unreadConversations
                        )
                    }

                    if !runningOnlyConversations.isEmpty {
                        sectionBlock(
                            title: "正在运行",
                            count: runningOnlyConversations.count,
                            tint: LiquidGlassTheme.successText(for: colorScheme),
                            items: runningOnlyConversations
                        )
                    }

                    if !standbyOnlyConversations.isEmpty {
                        sectionBlock(
                            title: "后台待命中",
                            count: standbyOnlyConversations.count,
                            tint: LiquidGlassTheme.warningText(for: colorScheme),
                            items: standbyOnlyConversations
                        )
                    }
                }
                .listStyle(.insetGrouped)
                .listSectionSpacing(14)
                .contentMargins(.top, 2, for: .scrollContent)
                .scrollContentBackground(.hidden)
                .scrollEdgeEffectStyle(.soft, for: .all)
                .refreshable {
                    await appState.connectActiveHost()
                }
            }
        }
        .navigationTitle("动态与提醒")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
    }

    @ViewBuilder
    private func sectionBlock(
        title: String,
        count: Int,
        tint: Color,
        items: [RemoteConversation]
    ) -> some View {
        Section {
            ForEach(items) { conv in
                NavigationLink(value: conv) {
                    WeChatStyleConversationRow(conversation: conv)
                }
                .listRowInsets(EdgeInsets(top: 12.5, leading: 15, bottom: 12.5, trailing: 14))
                .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))
                .alignmentGuide(.listRowSeparatorLeading) { _ in 15 }
            }
        } header: {
            HStack(spacing: 6) {
                Text(title)
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(tint)
                Text("\(count)")
                    .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                    .foregroundStyle(.tertiary)
                Spacer()
            }
            .textCase(nil)
        }
    }
}
