import SwiftUI

/// 手表完整配额池详情页：5 小时/周双进度条 + 本地 30s 倒计时 + 冷却防抖刷新
struct WatchQuotaDetailView: View {
    @Environment(WatchAppState.self) private var appState
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            let now = scenePhase == .active ? context.date : Date()
            ScrollView {
                VStack(alignment: .leading, spacing: 9) {
                    Button {
                        Task { await appState.refreshQuotasManually() }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "arrow.triangle.2.circlepath")
                                .font(.system(size: 11.5, weight: .semibold))
                            Text("刷新实时配额")
                                .font(.system(size: 12, weight: .semibold))
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 7)
                    }
                    .buttonStyle(.plain)
                    .watchGlassCapsule(appState.preferences.glassMaterial, tint: WatchTheme.brandBlue.opacity(0.55))

                    let groups = appState.studioOverview?.quotaGroups ?? []
                    if groups.isEmpty {
                        WatchStatusPlaceholderCard(
                            symbol: "gauge.with.dots.needle.0percent",
                            title: "暂无配额数据",
                            subtitle: "请确认桌面端 Antigravity 处于在线状态"
                        )
                    } else {
                        ForEach(groups) { group in
                            VStack(alignment: .leading, spacing: 7) {
                                HStack {
                                    Text(group.name)
                                        .font(.system(size: 12.5, weight: .semibold))
                                        .lineLimit(1)
                                    Spacer()
                                    Text(group.paceLabel)
                                        .font(.system(size: 10, weight: .semibold))
                                        .foregroundStyle(WatchTheme.paceColor(for: group.paceStatus))
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(WatchTheme.paceColor(for: group.paceStatus).opacity(0.16), in: Capsule())
                                }

                                if let five = group.fiveHour, five.available {
                                    WatchQuotaMeterRow(
                                        label: WatchTheme.isCompactWatch ? "5小时" : "5小时窗口",
                                        remainingPercent: (five.remaining ?? 0) * 100.0,
                                        resetText: StudioETAFormatter.resetCountdown(from: five.resetAt, now: now),
                                        tint: WatchTheme.paceColor(for: group.paceStatus)
                                    )
                                }
                                if let weekly = group.weekly, weekly.available {
                                    WatchQuotaMeterRow(
                                        label: WatchTheme.isCompactWatch ? "每周" : "每周额度",
                                        remainingPercent: (weekly.remaining ?? 0) * 100.0,
                                        resetText: StudioETAFormatter.resetCountdown(from: weekly.resetAt, now: now),
                                        tint: WatchTheme.brandBlue
                                    )
                                }
                                if let detail = group.paceDetail, !detail.isEmpty {
                                    Text(detail)
                                        .font(.system(size: 10))
                                        .foregroundStyle(.secondary)
                                        .lineLimit(2)
                                }
                            }
                            .watchCard(cornerRadius: 13, padding: 10)
                        }
                    }
                }
                .padding(.horizontal, WatchTheme.horizontalPadding)
                .padding(.bottom, 14)
            }
            .background(WatchAmbientBackground())
        }
        .navigationTitle("模型配额")
        .navigationBarTitleDisplayMode(.inline)
    }
}
