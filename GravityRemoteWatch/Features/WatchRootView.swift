import SwiftUI

enum WatchRootTab: Int, Hashable {
    case workspace = 0
    case conversations = 1
    case projects = 2
    case settings = 3
}

/// watchOS 原生 4 页水平分页根视图 + 顶部悬浮液态玻璃提示条
struct WatchRootView: View {
    @Environment(WatchAppState.self) private var appState
    @State private var selectedTab: WatchRootTab = .workspace

    #if DEBUG
    private var debugScene: String? {
        ProcessInfo.processInfo.environment["ANTIGRAVITY_WATCH_SCENE"]
    }
    #endif

    var body: some View {
        ZStack(alignment: .top) {
            #if DEBUG
            if let scene = debugScene, !scene.isEmpty {
                WatchDebugSceneRouter(scene: scene, selectedTab: $selectedTab)
            } else {
                mainTabContent
            }
            #else
            mainTabContent
            #endif

            if let message = appState.bannerMessage {
                WatchFloatingBanner(
                    message: message,
                    isError: appState.bannerIsError,
                    glassStyle: appState.preferences.glassMaterial
                )
                .padding(.top, 2)
                .transition(.move(edge: .top).combined(with: .opacity))
                .zIndex(99)
                .allowsHitTesting(false)
            }
        }
    }

    private var mainTabContent: some View {
        TabView(selection: $selectedTab) {
            NavigationStack {
                WatchWorkspaceView(selectedTab: $selectedTab)
            }
            .tag(WatchRootTab.workspace)

            NavigationStack {
                WatchConversationsView()
            }
            .tag(WatchRootTab.conversations)

            NavigationStack {
                WatchProjectsView()
            }
            .tag(WatchRootTab.projects)

            NavigationStack {
                WatchSettingsView()
            }
            .tag(WatchRootTab.settings)
        }
        .tabViewStyle(.page)
    }
}

#if DEBUG
/// 仅在 DEBUG 模拟器联调环境变量下启用的场景直达器（用于多尺寸真机表盘全页面视觉验收）
private struct WatchDebugSceneRouter: View {
    let scene: String
    @Binding var selectedTab: WatchRootTab
    @Environment(WatchAppState.self) private var appState
    @State private var demoModel: AntigravityModel = .gemini4Neon
    @State private var demoEffort: ThinkingEffortLevel = .extra
    @State private var demoPlanner: OrchestratorPlannerModel = .neon

    var body: some View {
        Group {
            switch scene {
            case "conversations":
                NavigationStack { WatchConversationsView() }
            case "projects":
                NavigationStack { WatchProjectsView() }
            case "settings":
                NavigationStack { WatchSettingsView() }
            case "quota":
                NavigationStack { WatchQuotaDetailView() }
            case "chat":
                if let conv = appState.conversations.first {
                    NavigationStack { WatchChatView(conversation: conv, initialScrollToBottom: true) }
                } else {
                    ProgressView("连接中…")
                }
            case "chat_top":
                if let conv = appState.conversations.first {
                    NavigationStack { WatchChatView(conversation: conv, initialScrollToBottom: false) }
                } else {
                    ProgressView("连接中…")
                }
            case "steps":
                if let conv = appState.conversations.first,
                   let msg = (appState.messagesByConversation[conv.id] ?? []).first(where: { $0.role == .assistant }) {
                    WatchExecutionStepsSheet(message: msg) { _, _, _ in }
                } else {
                    ProgressView("加载步骤…")
                        .task(id: appState.conversations.first?.id) {
                            if let conv = appState.conversations.first {
                                await appState.loadConversationHistory(conversationId: conv.id, force: true)
                            }
                        }
                }
            case "project_detail":
                if let proj = appState.projects.first(where: { !$0.isGlobal }) {
                    NavigationStack { WatchProjectDetailView(project: proj) }
                } else {
                    ProgressView("加载项目…")
                }
            case "quick_reply":
                WatchQuickReplySheet(isQueueing: false) { _ in }
            case "model_effort":
                WatchModelEffortSheet(
                    selectedModel: $demoModel,
                    selectedEffort: $demoEffort,
                    selectedPlanner: $demoPlanner
                )
            case "telemetry":
                WatchTelemetrySheet(
                    telemetry: appState.telemetryByConversation.values.first ?? ConversationTelemetry(
                        conversationId: "conv-watch-live",
                        modelLabel: "Gemini 4 Neon · 极高",
                        requests: 14,
                        context: ContextWindowTelemetry(
                            usedTokens: 186_000,
                            maxTokens: 500_000,
                            remainingTokens: 314_000,
                            usedFraction: 0.372,
                            breakdown: [],
                            compacted: true,
                            compactionCount: 1,
                            lastCompactedAt: nil,
                            isCompacting: false,
                            estimatedAfterCompaction: false
                        ),
                        cache: CacheTelemetry(
                            totalInputTokens: 1_240_000,
                            uncachedInputTokens: 210_000,
                            cacheReadTokens: 1_030_000,
                            cacheWriteTokens: 92_000,
                            outputTokens: 48_000,
                            thinkingOutputTokens: 26_000,
                            responseOutputTokens: 22_000,
                            hitRate: 0.831
                        ),
                        throughput: ThroughputTelemetry(
                            avgTps: 68.4,
                            latestTps: 74.2,
                            peakTps: 91.5,
                            recentTps: [62.1, 70.4, 74.2],
                            avgTtftSeconds: 1.4,
                            latestTtftSeconds: 1.1,
                            streamingSeconds: 38.6
                        )
                    ),
                    onSendCompact: {}
                )
            case "file_preview":
                WatchFilePreviewView(
                    uri: "file:///Users/demo/Projects/GravityRemote/WatchAppState.swift",
                    startLine: 12,
                    endLine: 18
                )
            default:
                NavigationStack { WatchWorkspaceView(selectedTab: $selectedTab) }
            }
        }
    }
}
#endif
