import SwiftUI

/// 抬腕首屏：工作台与实时总控
/// 信息优先级严格面向 Apple Watch 佩戴者设计：
/// 1. 顶部品牌与主机状态胶囊（一眼知晓连通/延迟，轻点切换/重连）
/// 2. 置顶「进行中任务急救卡」（只要桌面有 Agent 运行，无需翻找一键跟流或急停）
/// 3. 大触控「语音 / 快捷新对话」入口
/// 4. 配额池速览条（5h/周，点入看全部池倒计时）
/// 5. Studio 核心 2×2 KPI（lite=1 极速渲染）
struct WatchWorkspaceView: View {
    @Environment(WatchAppState.self) private var appState
    @Binding var selectedTab: WatchRootTab

    @State private var showHostSwitcher = false
    @State private var showNewConversation = false
    @State private var activeChatConversation: RemoteConversation?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                headerBar

                if appState.hosts.isEmpty {
                    unpairedHeroCard
                } else {
                    if !appState.runningConversations.isEmpty {
                        runningEmergencySection
                    }

                    quickStartActionRow

                    hostOverviewCard

                    if let overview = appState.studioOverview {
                        if !overview.quotaGroups.isEmpty {
                            quotaPreviewSection(groups: overview.quotaGroups)
                        }
                        studioKPISection(overview: overview)
                    } else if !appState.health.isConnected {
                        offlineRetryCard
                    }
                }
            }
            .padding(.horizontal, WatchTheme.horizontalPadding)
            .padding(.bottom, 24)
        }
        .background(
            WatchAmbientBackground(
                tintColor: appState.runningCount > 0 ? WatchTheme.brandBlue : Color.white
            )
        )
        .navigationTitle("工作台")
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(item: $activeChatConversation) { conv in
            WatchChatView(conversation: conv)
        }
        .sheet(isPresented: $showHostSwitcher) {
            WatchHostSwitcherSheet()
                .environment(appState)
        }
        .sheet(isPresented: $showNewConversation) {
            WatchNewConversationSheet { created in
                showNewConversation = false
                activeChatConversation = created
            }
            .environment(appState)
        }
    }

    // MARK: - 1. 顶部品牌与液态玻璃状态胶囊

    private var headerBar: some View {
        HStack(spacing: 6) {
            WatchAppIconBadge(size: 20)

            Button {
                WatchHaptics.tap()
                showHostSwitcher = true
            } label: {
                HStack(spacing: 5) {
                    WatchLiveStatusDot(
                        color: WatchTheme.statusColor(for: appState.health),
                        isPulsing: appState.health == .connecting || appState.isRefreshing,
                        size: 6.5
                    )
                    Text(appState.connectionBadgeTitle)
                        .font(.system(size: 11.5, weight: .semibold, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 5)
            }
            .buttonStyle(.plain)
            .watchGlassCapsule(appState.preferences.glassMaterial)

            Spacer(minLength: 2)

            Button {
                WatchHaptics.tap()
                Task { await appState.refreshCoreDashboard(force: true) }
            } label: {
                Group {
                    if appState.isRefreshing {
                        ProgressView()
                            .controlSize(.mini)
                    } else {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 11.5, weight: .semibold))
                    }
                }
                .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
            .watchGlassCapsule(appState.preferences.glassMaterial)
            .accessibilityLabel("刷新状态")
        }
        .padding(.top, 2)
    }

    // MARK: - 2. 置顶：进行中任务急救区

    private var runningEmergencySection: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 5) {
                WatchLiveStatusDot(color: WatchTheme.onlineGreen, isPulsing: true, size: 6.5)
                Text("进行中 (\(appState.runningConversations.count))")
                    .font(.system(size: 11.5, weight: .bold))
                    .foregroundStyle(WatchTheme.onlineGreen)
                Spacer()
            }
            .padding(.horizontal, 2)

            ForEach(appState.runningConversations.prefix(3)) { conv in
                HStack(spacing: 6) {
                    Button {
                        WatchHaptics.tap()
                        activeChatConversation = conv
                    } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(conv.displayTitle)
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(2)
                                .multilineTextAlignment(.leading)
                            if let preview = conv.state?.summary, !preview.isEmpty {
                                Text(preview)
                                    .font(.system(size: 10.5))
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .buttonStyle(.plain)

                    // 一键急停圆钮（大触控热区）
                    Button {
                        appState.cancelStream(conversationId: conv.id)
                    } label: {
                        Image(systemName: "stop.fill")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 28, height: 28)
                            .background(WatchTheme.dangerRed, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("停止运行")
                }
                .watchCard(
                    cornerRadius: 13,
                    fill: WatchTheme.onlineGreen.opacity(0.11),
                    border: WatchTheme.onlineGreen.opacity(0.35),
                    padding: 9
                )
            }
        }
    }

    // MARK: - 3. 一键语音/快捷新对话大按钮

    private var quickStartActionRow: some View {
        Button {
            WatchHaptics.tap()
            showNewConversation = true
        } label: {
            HStack(spacing: 7) {
                Image(systemName: "mic.badge.plus")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(.white)
                Text("新建指令对话")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(.white)
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(.white.opacity(0.75))
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8.5)
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(.plain)
        .watchGlassCapsule(appState.preferences.glassMaterial, tint: WatchTheme.brandBlue.opacity(0.82))
        .disabled(!appState.health.isConnected)
        .opacity(appState.health.isConnected ? 1 : 0.55)
    }

    // MARK: - 4. 主机状态紧凑卡

    private var hostOverviewCard: some View {
        Button {
            WatchHaptics.tap()
            showHostSwitcher = true
        } label: {
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(appState.selectedHost?.name ?? "未选择主机")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)

                    HStack(spacing: 4) {
                        Text(appState.isDesktopAntigravityOnline ? "桌面端在线" : "桌面端待机")
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(appState.isDesktopAntigravityOnline ? WatchTheme.onlineGreen : .secondary)
                        Text("·")
                            .foregroundStyle(.tertiary)
                        Text(appState.activeConnectionIsRemote ? "远程加密" : "局域网")
                            .font(.system(size: 10.5))
                            .foregroundStyle(.secondary)
                    }
                }
                Spacer(minLength: 4)
                Image(systemName: appState.activeConnectionIsRemote ? "globe" : "wifi")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.brandCyan)
            }
            .watchCard(cornerRadius: 13, padding: 9)
        }
        .buttonStyle(.plain)
    }

    // MARK: - 5. 配额速览区（点击进入完整配额页）

    private func quotaPreviewSection(groups: [StudioQuotaGroup]) -> some View {
        NavigationLink {
            WatchQuotaDetailView()
        } label: {
            VStack(alignment: .leading, spacing: 7) {
                HStack {
                    Label("模型配额", systemImage: "gauge.with.dots.needle.67percent")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(.primary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.system(size: 9.5, weight: .semibold))
                        .foregroundStyle(.tertiary)
                }

                ForEach(groups.prefix(2)) { group in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(group.name)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Spacer()
                            Text(group.paceLabel)
                                .font(.system(size: 9.5, weight: .semibold))
                                .foregroundStyle(WatchTheme.paceColor(for: group.paceStatus))
                        }

                        if let five = group.fiveHour, five.available {
                            WatchQuotaMeterRow(
                                label: "5小时",
                                remainingPercent: (five.remaining ?? 0) * 100.0,
                                resetText: nil,
                                tint: WatchTheme.paceColor(for: group.paceStatus)
                            )
                        }
                        if let weekly = group.weekly, weekly.available {
                            WatchQuotaMeterRow(
                                label: "每周",
                                remainingPercent: (weekly.remaining ?? 0) * 100.0,
                                resetText: nil,
                                tint: WatchTheme.brandBlue
                            )
                        }
                    }
                }
            }
            .watchCard(cornerRadius: 14, padding: 10)
        }
        .buttonStyle(.plain)
    }

    // MARK: - 6. Studio 2×2 核心 KPI

    private func studioKPISection(overview: StudioOverview) -> some View {
        let columns = [GridItem(.flexible(), spacing: 6), GridItem(.flexible(), spacing: 6)]
        return LazyVGrid(columns: columns, spacing: 6) {
            kpiTile(
                title: "总 Token",
                value: TokenNumberFormatter.chinese(overview.totalTokens),
                accent: WatchTheme.brandCyan
            )
            kpiTile(
                title: "缓存命中",
                value: "\(Int((overview.cacheHitRate * 100).rounded()))%",
                accent: WatchTheme.onlineGreen
            )
            kpiTile(
                title: "会话数",
                value: "\(overview.activeSessions)",
                accent: WatchTheme.brandBlue
            )
            kpiTile(
                title: "常用模型",
                value: {
                    if let fav = overview.favoriteModel, !fav.isEmpty {
                        return compactModelName(fav)
                    }
                    return "—"
                }(),
                accent: WatchTheme.accentSilver
            )
        }
    }

    private func kpiTile(title: String, value: String, accent: Color) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title)
                .font(.system(size: 10, weight: .medium))
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Text(value)
                .font(.system(size: 13.5, weight: .bold, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(accent)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .watchCard(cornerRadius: 12, padding: 8)
    }

    private func compactModelName(_ raw: String) -> String {
        raw.replacingOccurrences(of: "Gemini ", with: "G")
            .replacingOccurrences(of: "Claude ", with: "C")
            .replacingOccurrences(of: "Orchestrator", with: "编排器")
    }

    // MARK: - 未配对 / 离线状态卡

    private var unpairedHeroCard: some View {
        VStack(spacing: 7) {
            Text("连接 GravityRemote")
                .font(.system(size: 13.5, weight: .semibold))
            Text("从 iPhone 一键同步，或直接发现局域网 Mac")
                .font(.system(size: 10.5))
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .lineLimit(2)

            Button {
                appState.syncFromPhoneManually()
            } label: {
                HStack(spacing: 5) {
                    if appState.isSyncingFromPhone {
                        ProgressView().controlSize(.mini)
                    } else {
                        Image(systemName: "iphone.and.arrow.right.outward")
                            .font(.system(size: 11.5, weight: .semibold))
                    }
                    Text("从 iPhone 同步")
                        .font(.system(size: 12, weight: .semibold))
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .background(WatchTheme.brandBlue, in: Capsule())
            }
            .buttonStyle(.plain)

            Button {
                WatchHaptics.tap()
                showHostSwitcher = true
            } label: {
                Text("局域网发现 / 手动添加")
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(.primary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 7)
                    .background(Color.white.opacity(0.10), in: Capsule())
            }
            .buttonStyle(.plain)
        }
        .watchCard(cornerRadius: 14, padding: 10)
    }

    private var offlineRetryCard: some View {
        WatchStatusPlaceholderCard(
            symbol: "wifi.exclamationmark",
            title: "主机暂未连通",
            subtitle: "检查电脑端服务或网络连接后重试",
            actionTitle: "重新连接"
        ) {
            Task { await appState.connectActiveHost() }
        }
    }
}
