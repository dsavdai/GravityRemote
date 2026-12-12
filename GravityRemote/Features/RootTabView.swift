import SwiftUI

struct RootTabView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        @Bindable var state = appState

        ZStack(alignment: .top) {
            TabView(selection: $state.selectedTab) {
                Tab(value: MainTab.workspace) {
                    WorkspaceHomeView()
                } label: {
                    Label {
                        Text("工作台")
                    } icon: {
                        Image(uiImage: AgyIcon.templateImage(
                            .workspaceTab,
                            size: 24,
                            weight: 1.75,
                            filled: state.selectedTab == .workspace
                        ))
                    }
                }

                Tab(value: MainTab.conversations) {
                    ConversationsListView()
                } label: {
                    Label {
                        Text("会话")
                    } icon: {
                        Image(uiImage: AgyIcon.templateImage(
                            .threadsTab,
                            size: 24,
                            weight: 1.75,
                            filled: state.selectedTab == .conversations
                        ))
                    }
                }
                .badge(appState.attentionBadgeCount)

                Tab(value: MainTab.settings) {
                    SettingsView()
                } label: {
                    Label {
                        Text("设置")
                    } icon: {
                        Image(uiImage: AgyIcon.templateImage(
                            .settingsTab,
                            size: 24,
                            weight: 1.75,
                            filled: state.selectedTab == .settings
                        ))
                    }
                }
            }
            .tint(LiquidGlassTheme.adaptiveAccent(for: colorScheme))

            if let banner = appState.bannerMessage {
                let isError = banner.contains("失败") || banner.contains("异常") || banner.contains("不可达") || banner.contains("错误")
                let isSuccess = banner.contains("已") || banner.contains("成功") || banner.contains("完成")
                HStack(spacing: 7) {
                    Image(systemName: isError ? "exclamationmark.circle.fill" : (isSuccess ? "checkmark.circle.fill" : "info.circle.fill"))
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(
                            isError
                                ? LiquidGlassTheme.dangerText(for: colorScheme)
                                : (isSuccess ? LiquidGlassTheme.successText(for: colorScheme) : LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                        )
                    Text(banner)
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(.primary)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 9.5)
                .glassEffect(appState.preferences.glassMaterial.swiftUIGlass, in: .capsule)
                .padding(.top, 8)
                .padding(.horizontal, 18)
                .transition(.move(edge: .top).combined(with: .opacity))
                .allowsHitTesting(false)
                .zIndex(99)
            }
        }
        .animation(.smooth(duration: 0.25), value: appState.bannerMessage)
    }
}
