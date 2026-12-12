import Foundation
import SwiftUI
import Observation

extension Notification.Name {
    static let antigravityWatchSyncNeeded = Notification.Name("com.antigravity.remote.watchSyncNeeded")
}

enum MainTab: Hashable {
    case workspace
    case conversations
    case settings
}

@MainActor
@Observable
final class AppState {
    // MARK: - Navigation & Lifecycle
    var selectedTab: MainTab = .workspace
    var isSceneActive: Bool = true
    var viewingConversationId: String?

    // MARK: - Preferences & Hosts
    var preferences: AppPreferences {
        didSet { persistPreferences() }
    }
    var hosts: [HostProfile] = [] {
        didSet { persistHosts() }
    }
    var selectedHostId: UUID? {
        didSet { persistSelectedHostId() }
    }

    // MARK: - Connection, Studio & Conversations
    var directHealth: ConnectionHealth = .idle
    var activeEndpointKind: String = "局域网"
    var resolvedBaseURL: URL?
    var hostHealthSummary: BridgeHealthResponse?
    var isAntigravityOnline: Bool = false

    var studioTab: StudioTab = .overview
    var studioRange: StudioTimeRange = .all
    var studioWorkspace: String = "all"
    var studioIncludeArchived: Bool = true
    var studioOverview: StudioOverview?
    var isLoadingStudio: Bool = false
    var isRefreshingQuotas: Bool = false
    var lastQuotaManualRefreshAt: Date?
    var modelCatalog: RemoteModelCatalog?

    var conversations: [RemoteConversation] = []
    var nextConversationsPageToken: String?
    var isLoadingConversations: Bool = false
    var isLoadingMoreConversations: Bool = false
    var conversationsError: String?
    var activeConversationId: String?
    var pendingNavigationConversation: RemoteConversation?
    var messagesByConversation: [String: [ChatMessage]] = [:]
    var loadingHistoryConversationIds: Set<String> = []
    var historyErrorByConversation: [String: String] = [:]
    var telemetryByConversation: [String: ConversationTelemetry] = [:]
    var detectedModelByConversation: [String: ConversationDetectedModel] = [:]
    var projectNameByConversation: [String: String] = [:]
    var streamingConversationIds: Set<String> = []
    var bannerMessage: String?

    // MARK: - Projects (First-Class Workspace State)
    var projects: [ProjectSummary] = []
    var isLoadingProjects: Bool = false
    var defaultProjectDir: String = ""
    var lastSelectedProjectId: String?
    var selectedQuickProjectId: String?

    // MARK: - Services
    let networkMonitor = NetworkMonitor()
    let bonjourDiscovery = BonjourDiscoveryService()
    private let apiClient = ConversationServiceClient()
    private let streamClient = StreamingSessionClient()
    private var activeStreamTasks: [String: Task<Void, Never>] = [:]
    private var activeStreamTokens: [String: UUID] = [:]
    private var pendingAttachmentsByMessageId: [String: [PendingComposerAttachment]] = [:]
    private var liveSyncTask: Task<Void, Never>?
    private var studioOverviewTask: Task<Void, Never>?
    private var studioRequestGeneration: Int = 0
    private var lastKnownStudioRevision: Int?
    private var consecutiveOfflineChecks: Int = 0
    private var isConnecting: Bool = false
    private var activeConnectToken: UUID?
    private var connectionGeneration: Int = 0
    private var projectsRequestGeneration: Int = 0
    private var locallyViewedAtByConversation: [String: Date] = [:]
    private static let maxMediaCacheBytes = 48 * 1024 * 1024
    private var mediaCache: [String: Data] = [:]
    private var mediaCacheOrder: [String] = []
    private var mediaCacheTotalBytes: Int = 0
    private var historyETagByConversation: [String: String] = [:]
    private var historyLoadToken: [String: UUID] = [:]
    private var lastHistorySyncAtByConversation: [String: Date] = [:]
    private var lastTelemetrySyncAtByConversation: [String: Date] = [:]
    private var isTryingLanUpgrade: Bool = false
    private var loadedExtraConversationPages: Bool = false
    private var bannerToken: Int = 0
    private var bannerDismissTask: Task<Void, Never>?

    private enum PendingStreamDeltaOp {
        case text(stepIndex: Int?, chunk: String)
        case thought(stepIndex: Int?, chunk: String)
    }

    private struct StreamDeltaBuffer {
        var assistantMessageId: String
        var ops: [PendingStreamDeltaOp] = []
        var flushTask: Task<Void, Never>?
    }

    private var streamDeltaBuffers: [String: StreamDeltaBuffer] = [:]

    private enum StorageKey {
        static let preferences = "antigravity.remote.preferences.v3"
        static let hosts = "antigravity.remote.hosts.v2"
        static let selectedHostId = "antigravity.remote.selectedHostId.v2"
        static let studioScopeArchived = "antigravity.remote.studioIncludeArchived.v1"
        static let studioCacheFileName = "studio_overview_v2.json"
    }

    init() {
        if let data = UserDefaults.standard.data(forKey: StorageKey.preferences),
           let decoded = try? JSONDecoder().decode(AppPreferences.self, from: data) {
            self.preferences = decoded
        } else {
            self.preferences = AppPreferences()
        }

        if UserDefaults.standard.object(forKey: StorageKey.studioScopeArchived) != nil {
            self.studioIncludeArchived = UserDefaults.standard.bool(forKey: StorageKey.studioScopeArchived)
        }

        if let data = UserDefaults.standard.data(forKey: StorageKey.hosts),
           let decoded = try? JSONDecoder().decode([HostProfile].self, from: data),
           !decoded.isEmpty {
            self.hosts = decoded
        } else {
            self.hosts = []
            self.selectedHostId = nil
        }

        if self.selectedHostId == nil {
            if let rawId = UserDefaults.standard.string(forKey: StorageKey.selectedHostId),
               let uuid = UUID(uuidString: rawId),
               self.hosts.contains(where: { $0.id == uuid }) {
                self.selectedHostId = uuid
            } else {
                self.selectedHostId = self.hosts.first?.id
            }
        }

        loadStudioCache()
        startLiveSyncLoop()
        WatchSyncBridge.shared.activate()
        notifyWatchSnapshotChanged()
    }

    var selectedHost: HostProfile? {
        guard let selectedHostId else { return hosts.first }
        return hosts.first(where: { $0.id == selectedHostId }) ?? hosts.first
    }

    var activeConnectionHealth: ConnectionHealth {
        directHealth
    }

    var activeHostDisplayName: String {
        selectedHost?.name ?? "未连接主机"
    }

    var availableOrchestratorPlanners: [OrchestratorPlannerModel] {
        guard let remote = modelCatalog?.orchestratorPlanners, !remote.isEmpty else {
            return OrchestratorPlannerModel.allCases
        }
        let mapped = remote.compactMap { OrchestratorPlannerModel(rawValue: $0.id) }
        return mapped.isEmpty ? OrchestratorPlannerModel.allCases : mapped
    }

    var effectiveBaseURL: URL? {
        resolvedBaseURL ?? selectedHost?.normalizedBaseURL ?? selectedHost?.normalizedRemoteURL
    }

    // MARK: - Studio Filter Controls

    private func scheduleStudioOverviewRefresh(force: Bool, silent: Bool) {
        studioOverviewTask?.cancel()
        studioOverviewTask = Task { [weak self] in
            await self?.refreshStudioOverview(force: force, silent: silent)
        }
    }

    func setStudioRange(_ range: StudioTimeRange) {
        guard studioRange != range else { return }
        studioRange = range
        lastKnownStudioRevision = nil
        scheduleStudioOverviewRefresh(force: true, silent: true)
    }

    func setStudioWorkspace(_ workspace: String) {
        guard studioWorkspace != workspace else { return }
        studioWorkspace = workspace
        lastKnownStudioRevision = nil
        scheduleStudioOverviewRefresh(force: true, silent: true)
    }

    func toggleStudioIncludeArchived() {
        studioIncludeArchived.toggle()
        UserDefaults.standard.set(studioIncludeArchived, forKey: StorageKey.studioScopeArchived)
        lastKnownStudioRevision = nil
        scheduleStudioOverviewRefresh(force: true, silent: true)
    }

    func selectStudioTab(_ tab: StudioTab) {
        studioTab = tab
        if tab == .quotas && (studioOverview?.quotaGroups.isEmpty ?? true) {
            Task { await refreshStudioQuotasManually(forceCooldownBypass: true) }
        }
    }

    // MARK: - Host Management

    func token(for host: HostProfile) -> String {
        KeychainStore.load(for: host.tokenKeychainAccount) ?? ""
    }

    private func resetHostSessionState(clearStudioCache: Bool = false) {
        connectionGeneration &+= 1
        activeConnectToken = nil
        isConnecting = false

        for task in activeStreamTasks.values {
            task.cancel()
        }
        activeStreamTasks.removeAll()
        activeStreamTokens.removeAll()
        clearAllStreamDeltaBuffers()
        streamingConversationIds.removeAll()
        pendingAttachmentsByMessageId.removeAll()

        studioOverviewTask?.cancel()
        studioOverviewTask = nil
        studioRequestGeneration &+= 1
        projectsRequestGeneration &+= 1
        isLoadingStudio = false
        isRefreshingQuotas = false
        lastQuotaManualRefreshAt = nil
        isLoadingConversations = false
        locallyViewedAtByConversation.removeAll()

        resolvedBaseURL = nil
        hostHealthSummary = nil
        isAntigravityOnline = false
        consecutiveOfflineChecks = 0
        lastKnownStudioRevision = nil
        studioOverview = nil
        studioWorkspace = "all"
        modelCatalog = nil

        conversations = []
        nextConversationsPageToken = nil
        isLoadingMoreConversations = false
        loadedExtraConversationPages = false
        conversationsError = nil
        activeConversationId = nil
        pendingNavigationConversation = nil
        messagesByConversation.removeAll()
        loadingHistoryConversationIds.removeAll()
        historyErrorByConversation.removeAll()
        historyETagByConversation.removeAll()
        historyLoadToken.removeAll()
        lastHistorySyncAtByConversation.removeAll()
        lastTelemetrySyncAtByConversation.removeAll()
        telemetryByConversation.removeAll()
        detectedModelByConversation.removeAll()
        projectNameByConversation.removeAll()
        clearMediaCache()

        projects = []
        isLoadingProjects = false
        defaultProjectDir = ""
        lastSelectedProjectId = nil
        selectedQuickProjectId = nil

        if clearStudioCache, let url = studioCacheFileURL() {
            try? FileManager.default.removeItem(at: url)
        }
    }

    /// 支持从相机扫码或系统深链（gravityremote://pair?name=...&lan=...&remote=...&token=...）一秒配对并直连
    func importPairingURL(_ url: URL) {
        guard url.scheme?.lowercased() == "gravityremote",
              let comps = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let items = comps.queryItems else {
            return
        }
        var map: [String: String] = [:]
        for it in items {
            if let v = it.value?.trimmingCharacters(in: .whitespacesAndNewlines), !v.isEmpty {
                map[it.name.lowercased()] = v
            }
        }
        let lan = map["lan"] ?? ""
        let remote = map["remote"] ?? ""
        guard !lan.isEmpty || !remote.isEmpty else { return }
        let hostName = map["name"] ?? "我的 Mac"
        let token = map["token"] ?? ""

        let existing = hosts.first { h in
            (!lan.isEmpty && h.baseURLString.lowercased() == lan.lowercased())
                || (!remote.isEmpty && (h.remoteURLString?.lowercased() == remote.lowercased()))
        }
        let profile = HostProfile(
            id: existing?.id ?? UUID(),
            name: hostName,
            baseURLString: lan,
            remoteURLString: remote.isEmpty ? nil : remote,
            useTLS: lan.lowercased().hasPrefix("https://"),
            isBonjourDiscovered: true,
            deviceSubtitle: remote.isEmpty ? "已配对 · 局域网直连" : "已配对 · 局域网 / 外网双通道"
        )
        saveHost(profile, token: token)
    }

    func saveHost(_ profile: HostProfile, token: String) {
        KeychainStore.save(token: token.trimmingCharacters(in: .whitespacesAndNewlines), for: profile.tokenKeychainAccount)
        let wasSameHost = (selectedHostId == profile.id)
        if let idx = hosts.firstIndex(where: { $0.id == profile.id }) {
            hosts[idx] = profile
        } else {
            hosts.append(profile)
        }
        if !wasSameHost {
            resetHostSessionState()
        } else {
            connectionGeneration &+= 1
            resolvedBaseURL = nil
            consecutiveOfflineChecks = 0
        }
        selectedHostId = profile.id
        notifyWatchSnapshotChanged()
        Task { await connectActiveHost(forceNewGeneration: true) }
    }

    func adoptDiscoveredHost(_ discovered: DiscoveredHost, token: String) {
        if let existing = hosts.firstIndex(where: { $0.baseURLString == discovered.addressString }) {
            let targetId = hosts[existing].id
            hosts[existing].name = discovered.name
            if let ts = discovered.tailscaleAddress, (hosts[existing].remoteURLString?.isEmpty ?? true) {
                hosts[existing].remoteURLString = ts
            }
            if !token.isEmpty {
                KeychainStore.save(token: token, for: hosts[existing].tokenKeychainAccount)
            }
            if selectedHostId != targetId {
                resetHostSessionState()
            } else {
                connectionGeneration &+= 1
                resolvedBaseURL = nil
                consecutiveOfflineChecks = 0
            }
            selectedHostId = targetId
            notifyWatchSnapshotChanged()
            Task { await connectActiveHost(forceNewGeneration: true) }
        } else {
            let profile = HostProfile(
                name: discovered.name,
                baseURLString: discovered.addressString,
                remoteURLString: discovered.tailscaleAddress,
                useTLS: false,
                isBonjourDiscovered: true,
                deviceSubtitle: discovered.version.map { "局域网 · \($0)" } ?? "局域网主机"
            )
            saveHost(profile, token: token)
        }
    }

    func deleteHost(_ profile: HostProfile) {
        let deletingCurrent = (selectedHostId == profile.id)
        KeychainStore.delete(for: profile.tokenKeychainAccount)
        hosts.removeAll { $0.id == profile.id }
        if deletingCurrent {
            resetHostSessionState()
            selectedHostId = hosts.first?.id
            if hosts.isEmpty {
                directHealth = .idle
            } else {
                directHealth = .connecting
                Task { await connectActiveHost(forceNewGeneration: true) }
            }
        } else if hosts.isEmpty {
            resetHostSessionState()
            selectedHostId = nil
            directHealth = .idle
        }
    }

    func selectHost(_ profile: HostProfile) {
        guard selectedHostId != profile.id || !directHealth.isConnected else { return }
        if selectedHostId != profile.id {
            resetHostSessionState()
        } else {
            connectionGeneration &+= 1
            consecutiveOfflineChecks = 0
            lastKnownStudioRevision = nil
        }
        selectedHostId = profile.id
        Task { await connectActiveHost(forceNewGeneration: true) }
    }

    // MARK: - Direct Connection & Studio / Conversations / Projects Sync

    private struct ProbeSuccess: Sendable {
        let url: URL
        let isRemote: Bool
        let health: BridgeHealthResponse
        let latencyMs: Int
    }

    func connectActiveHost(silent: Bool = false, forceNewGeneration: Bool = false) async {
        if !forceNewGeneration && isConnecting {
            return
        }
        guard let host = selectedHost else {
            directHealth = .idle
            resolvedBaseURL = nil
            isAntigravityOnline = false
            return
        }
        let endpoints = host.probeEndpoints
        guard !endpoints.isEmpty else {
            directHealth = .idle
            return
        }

        if forceNewGeneration {
            connectionGeneration &+= 1
        }
        let gen = connectionGeneration
        let targetHostId = host.id
        let connectToken = UUID()
        activeConnectToken = connectToken
        isConnecting = true
        defer {
            if activeConnectToken == connectToken {
                isConnecting = false
                activeConnectToken = nil
            }
        }

        if !silent && (!directHealth.isConnected || forceNewGeneration) {
            directHealth = .connecting
        }
        let authToken = token(for: host)
        let client = apiClient

        // 并发竞速探测所有端点：局域网优先给予真正 250ms 窗口；出门 5G 时绝不死等 2.5s LAN 超时
        enum ProbeEvent: Sendable {
            case hit(ProbeSuccess)
            case miss
            case lanWindowExpired
        }
        let winner: ProbeSuccess? = await withTaskGroup(of: ProbeEvent.self) { group in
            for ep in endpoints {
                group.addTask {
                    let timeout: TimeInterval = ep.isRemote ? 5.0 : 2.5
                    guard let (health, ms) = try? await client.checkHealth(baseURL: ep.url, token: authToken, timeout: timeout) else {
                        return .miss
                    }
                    return .hit(ProbeSuccess(url: ep.url, isRemote: ep.isRemote, health: health, latencyMs: ms))
                }
            }

            var remoteCandidate: ProbeSuccess?
            var startedLanGraceTimer = false
            for await event in group {
                switch event {
                case .hit(let hit):
                    if !hit.isRemote {
                        group.cancelAll()
                        return hit
                    }
                    if remoteCandidate == nil {
                        remoteCandidate = hit
                        if !startedLanGraceTimer {
                            startedLanGraceTimer = true
                            group.addTask {
                                try? await Task.sleep(for: .milliseconds(250))
                                return .lanWindowExpired
                            }
                        }
                    }
                case .lanWindowExpired:
                    if let remoteCandidate {
                        group.cancelAll()
                        return remoteCandidate
                    }
                case .miss:
                    continue
                }
            }
            return remoteCandidate
        }

        guard selectedHostId == targetHostId && gen == connectionGeneration else { return }

        if let winner {
            applyConnectedHealth(winner.health, latencyMs: winner.latencyMs, baseURL: winner.url, isRemote: winner.isRemote, for: targetHostId)
            async let convTask: Void = refreshConversations(includeArchived: true, silent: silent)
            async let projTask: Void = refreshProjects(force: false, silent: silent)
            async let studioTask: Void = refreshStudioOverview(force: true, silent: silent)
            async let modelTask: Void = refreshModelCatalog()
            _ = await (convTask, projTask, studioTask, modelTask)
            return
        }

        consecutiveOfflineChecks += 1
        isAntigravityOnline = false
        directHealth = .offline(reason: "局域网与外网通道均暂不可达")
    }

    private func applyConnectedHealth(
        _ health: BridgeHealthResponse,
        latencyMs: Int,
        baseURL: URL,
        isRemote: Bool,
        for hostId: UUID
    ) {
        resolvedBaseURL = baseURL
        activeEndpointKind = isRemote ? "外网远程" : "局域网"
        hostHealthSummary = health
        isAntigravityOnline = health.antigravityOnline ?? health.languageServerConnected ?? false
        directHealth = .connected(latencyMs: latencyMs)
        consecutiveOfflineChecks = 0

        if let idx = hosts.firstIndex(where: { $0.id == hostId }) {
            hosts[idx].lastConnectedAt = Date()
            // 连上一次自动学习并补齐电脑的双通道地址（若本地还是私网 100.x 且下发了公网 HTTPS 则自动升级）
            if let tsURL = health.tailscaleURL, !tsURL.isEmpty {
                let currentRemote = hosts[idx].remoteURLString?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let shouldUpgradePrivateToPublic = currentRemote.hasPrefix("http://100.") && tsURL.hasPrefix("https://")
                if currentRemote.isEmpty || shouldUpgradePrivateToPublic {
                    hosts[idx].remoteURLString = tsURL
                }
            }
            if let lanURL = health.lanURL?.trimmingCharacters(in: .whitespacesAndNewlines),
               !lanURL.isEmpty,
               (lanURL.hasPrefix("http://") || lanURL.hasPrefix("https://")),
               hosts[idx].baseURLString.trimmingCharacters(in: .whitespacesAndNewlines) != lanURL {
                hosts[idx].baseURLString = lanURL
                // 当外网重连后学习到了电脑最新局域网 IP（如 DHCP 变更），立即静默试探一次局域网直连，连通则无缝切回低延迟内网
                if isRemote, let candidateURL = URL(string: lanURL) {
                    trySilentUpgradeToLAN(lanURL: candidateURL, hostId: hostId, authToken: token(for: hosts[idx]))
                }
            }
        }
    }

    private func trySilentUpgradeToLAN(lanURL: URL, hostId: UUID, authToken: String) {
        guard !isTryingLanUpgrade else { return }
        let gen = connectionGeneration
        let client = apiClient
        isTryingLanUpgrade = true
        Task { [weak self] in
            defer {
                Task { @MainActor [weak self] in
                    self?.isTryingLanUpgrade = false
                }
            }
            guard let (lanHealth, ms) = try? await client.checkHealth(baseURL: lanURL, token: authToken, timeout: 1.8) else {
                return
            }
            await MainActor.run { [weak self] in
                guard let self, self.selectedHostId == hostId, self.connectionGeneration == gen else { return }
                self.resolvedBaseURL = lanURL
                self.activeEndpointKind = "局域网"
                self.hostHealthSummary = lanHealth
                self.isAntigravityOnline = lanHealth.antigravityOnline ?? lanHealth.languageServerConnected ?? false
                self.directHealth = .connected(latencyMs: ms)
            }
        }
    }

    func refreshStudioOverview(force: Bool = false, silent: Bool = false) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        studioRequestGeneration &+= 1
        let reqGen = studioRequestGeneration
        let reqRange = studioRange
        let reqWorkspace = studioWorkspace
        let reqIncludeArchived = studioIncludeArchived
        if !silent && studioOverview == nil {
            isLoadingStudio = true
        } else if !silent && force {
            isLoadingStudio = true
        }
        defer {
            if studioRequestGeneration == reqGen {
                isLoadingStudio = false
            }
        }

        let authToken = token(for: host)
        do {
            let rev = force ? nil : lastKnownStudioRevision
            let result = try await apiClient.fetchStudioOverview(
                baseURL: baseURL,
                token: authToken,
                range: reqRange,
                workspace: reqWorkspace,
                includeArchived: reqIncludeArchived,
                knownRevision: rev
            )
            guard !Task.isCancelled,
                  selectedHostId == targetHostId,
                  gen == connectionGeneration,
                  reqGen == studioRequestGeneration,
                  reqRange == studioRange,
                  reqWorkspace == studioWorkspace,
                  reqIncludeArchived == studioIncludeArchived else {
                return
            }
            switch result {
            case .notModified:
                break
            case .updated(let overview):
                studioOverview = overview
                lastKnownStudioRevision = overview.revision
                isAntigravityOnline = overview.antigravityOnline
                if studioWorkspace != "all" && !overview.workspaces.isEmpty && !overview.workspaces.contains(where: { $0.id == studioWorkspace }) {
                    studioWorkspace = "all"
                    lastKnownStudioRevision = nil
                    Task { [weak self] in
                        await self?.refreshStudioOverview(force: true, silent: true)
                    }
                }
                persistStudioCache(overview)
            }
        } catch {
            // 保留上次缓存数据
        }
    }

    func refreshStudioQuotasManually(forceCooldownBypass: Bool = false) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        if !forceCooldownBypass, let lastAt = lastQuotaManualRefreshAt, Date().timeIntervalSince(lastAt) < 5 {
            return
        }
        guard !isRefreshingQuotas else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        isRefreshingQuotas = true
        lastQuotaManualRefreshAt = Date()
        defer {
            if selectedHostId == targetHostId && gen == connectionGeneration {
                isRefreshingQuotas = false
            }
        }

        let authToken = token(for: host)
        do {
            let resp = try await apiClient.refreshStudioQuotas(baseURL: baseURL, token: authToken)
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            if var current = studioOverview {
                current.quotaGroups = resp.quotaGroups
                current.quotaUpdatedAt = resp.quotaUpdatedAt
                if let online = resp.antigravityOnline {
                    current.antigravityOnline = online
                    isAntigravityOnline = online
                }
                studioOverview = current
                persistStudioCache(current)
            } else {
                await refreshStudioOverview(force: true, silent: true)
            }
        } catch {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            if !forceCooldownBypass {
                showBanner("刷新配额失败：\(error.localizedDescription)")
            }
        }
    }

    func refreshModelCatalog() async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        let authToken = token(for: host)
        if let catalog = try? await apiClient.fetchModelCatalog(baseURL: baseURL, token: authToken) {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            modelCatalog = catalog
        }
    }

    // MARK: - Projects & Remote Filesystem

    var nonGlobalProjects: [ProjectSummary] {
        projects.filter { !$0.isGlobal && !$0.isSidecar }
    }

    var activeNonGlobalProjects: [ProjectSummary] {
        nonGlobalProjects.filter { !$0.archived }
    }

    var globalProjectSummary: ProjectSummary {
        if let serverGlobal = projects.first(where: { $0.isGlobal }) {
            return serverGlobal
        }
        let globalConvs = conversations.filter { isGlobalConversation($0) }
        let activeCount = globalConvs.filter { !$0.isArchived }.count
        let runningCount = globalConvs.filter { $0.runState.isActive }.count
        let latest = globalConvs.compactMap(\.updatedDate).max()
        return ProjectSummary(
            id: "outside-of-project",
            name: "全局工作区",
            isGlobal: true,
            isSidecar: false,
            archived: false,
            folders: [],
            primaryPath: nil,
            workspaceLabel: "全局工作区",
            conversationCount: globalConvs.count,
            activeConversationCount: activeCount,
            runningConversationCount: runningCount,
            totalTokens: 0,
            lastActiveAt: latest.map { AntigravityDateCodec.format($0) }
        )
    }

    func project(for id: String?) -> ProjectSummary? {
        guard let raw = id?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        if raw == "outside-of-project" {
            return projects.first(where: { $0.isGlobal })
        }
        return projects.first(where: { $0.id == raw })
    }

    func isGlobalConversation(_ conversation: RemoteConversation) -> Bool {
        guard let raw = conversation.metadata?.projectId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty,
              raw != "outside-of-project" else {
            return true
        }
        if let matched = projects.first(where: { $0.id == raw }) {
            return matched.isGlobal
        }
        return false
    }

    func projectDisplayName(forProjectId projectId: String?) -> String {
        guard let raw = projectId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty,
              raw != "outside-of-project" else {
            return "全局工作区"
        }
        if let matched = projects.first(where: { $0.id == raw }) {
            return matched.isGlobal ? "全局工作区" : matched.name
        }
        if let ws = studioOverview?.workspaces.first(where: { $0.projectId == raw }), !ws.id.isEmpty {
            return ws.id
        }
        // 绝不向用户裸露 36 位 UUID
        if UUID(uuidString: raw) != nil {
            return "全局工作区"
        }
        return raw
    }

    func projectDisplayName(for conversation: RemoteConversation) -> String {
        if let rawPid = conversation.metadata?.projectId?.trimmingCharacters(in: .whitespacesAndNewlines),
           !rawPid.isEmpty,
           rawPid != "outside-of-project" {
            if let matched = projects.first(where: { $0.id == rawPid }) {
                return matched.isGlobal ? "全局工作区" : matched.name
            }
            if let cachedName = projectNameByConversation[conversation.id]?.trimmingCharacters(in: .whitespacesAndNewlines),
               !cachedName.isEmpty,
               UUID(uuidString: cachedName) == nil {
                return cachedName
            }
            if let ws = studioOverview?.workspaces.first(where: { $0.projectId == rawPid }), !ws.id.isEmpty {
                return ws.id
            }
            if UUID(uuidString: rawPid) != nil {
                return "全局工作区"
            }
            return rawPid
        }
        if let cachedName = projectNameByConversation[conversation.id]?.trimmingCharacters(in: .whitespacesAndNewlines),
           !cachedName.isEmpty,
           UUID(uuidString: cachedName) == nil {
            return cachedName
        }
        return "全局工作区"
    }

    func refreshProjects(force: Bool = false, silent: Bool = true) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        projectsRequestGeneration &+= 1
        let reqGen = projectsRequestGeneration
        if !silent && projects.isEmpty {
            isLoadingProjects = true
        } else if !silent && force {
            isLoadingProjects = true
        }
        defer {
            if selectedHostId == targetHostId && gen == connectionGeneration && reqGen == projectsRequestGeneration {
                isLoadingProjects = false
            }
        }

        do {
            let resp = try await apiClient.fetchProjects(
                baseURL: baseURL,
                token: token(for: host),
                includeSidecars: false,
                includeArchived: true,
                force: force
            )
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            if resp.projects != projects {
                projects = resp.projects
            }
            if let dir = resp.defaultProjectDir, !dir.isEmpty {
                defaultProjectDir = dir
            }
            if let lastId = resp.lastSelectedProjectId, !lastId.isEmpty {
                lastSelectedProjectId = lastId
            }
            if let quickId = selectedQuickProjectId,
               !projects.contains(where: { $0.id == quickId && !$0.archived }) {
                selectedQuickProjectId = nil
            }
        } catch {
            if !silent {
                showBanner("刷新项目失败：\(error.localizedDescription)")
            }
        }
    }

    @discardableResult
    func createProject(name: String, folderPaths: [String], createDirectory: Bool) async throws -> ProjectSummary {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        let gen = connectionGeneration
        let targetHostId = host.id
        let created = try await apiClient.createProject(
            baseURL: baseURL,
            token: token(for: host),
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            folderPaths: folderPaths,
            createDirectory: createDirectory
        )
        guard selectedHostId == targetHostId && gen == connectionGeneration else { return created }
        await refreshProjects(force: true, silent: true)
        showBanner("已创建项目「\(created.name)」")
        return created
    }

    @discardableResult
    func updateProject(
        projectId: String,
        name: String? = nil,
        folderPaths: [String]? = nil,
        archived: Bool? = nil
    ) async throws -> ProjectSummary {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        let gen = connectionGeneration
        let targetHostId = host.id
        let updated = try await apiClient.updateProject(
            baseURL: baseURL,
            token: token(for: host),
            projectId: projectId,
            name: name?.trimmingCharacters(in: .whitespacesAndNewlines),
            folderPaths: folderPaths,
            archived: archived
        )
        guard selectedHostId == targetHostId && gen == connectionGeneration else { return updated }
        if let idx = projects.firstIndex(where: { $0.id == updated.id }) {
            projects[idx] = updated
        }
        await refreshProjects(force: true, silent: true)
        return updated
    }

    func deleteProject(projectId: String) async throws {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        let gen = connectionGeneration
        let targetHostId = host.id
        _ = try await apiClient.deleteProject(
            baseURL: baseURL,
            token: token(for: host),
            projectId: projectId
        )
        guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
        projects.removeAll { $0.id == projectId }
        if selectedQuickProjectId == projectId {
            selectedQuickProjectId = nil
        }
        if lastSelectedProjectId == projectId {
            lastSelectedProjectId = nil
        }
        await refreshProjects(force: true, silent: true)
        showBanner("已移除项目记录（未删除本地文件）")
    }

    func browseRemoteDirectory(
        path: String? = nil,
        dirsOnly: Bool = false,
        showHidden: Bool = false
    ) async throws -> FsBrowseResponse {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        return try await apiClient.browseRemoteDirectory(
            baseURL: baseURL,
            token: token(for: host),
            path: path,
            dirsOnly: dirsOnly,
            showHidden: showHidden
        )
    }

    func createRemoteDirectory(parentPath: String, name: String) async throws -> FsMkdirResponse {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        return try await apiClient.createRemoteDirectory(
            baseURL: baseURL,
            token: token(for: host),
            parentPath: parentPath,
            name: name.trimmingCharacters(in: .whitespacesAndNewlines)
        )
    }

    func openConversationInTab(_ conversationId: String) {
        activeConversationId = conversationId
        selectedTab = .conversations
        if let found = conversations.first(where: { $0.id == conversationId }) {
            pendingNavigationConversation = found
            return
        }
        if let runningItem = studioOverview?.runningItems.first(where: { $0.id == conversationId }) {
            pendingNavigationConversation = RemoteConversation(
                id: runningItem.id,
                metadata: nil,
                annotations: ConversationAnnotations(title: runningItem.title),
                state: ConversationState(summary: "任务执行中", runState: .running, updateTime: nil)
            )
        } else {
            pendingNavigationConversation = RemoteConversation(
                id: conversationId,
                metadata: nil,
                annotations: nil,
                state: nil
            )
        }

        // 不在前 60 条分页列表中时，异步拉取元信息补全至列表，NativeChatView 的 liveConversation 会自动刷新标题与项目
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        let authToken = token(for: host)
        Task { [weak self] in
            guard let self else { return }
            if let fetched = try? await self.apiClient.getConversation(
                baseURL: baseURL,
                token: authToken,
                conversationId: conversationId
            ) {
                guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                if let idx = self.conversations.firstIndex(where: { $0.id == fetched.id }) {
                    self.conversations[idx] = fetched
                } else {
                    self.conversations.append(fetched)
                }
            }
        }
    }

    func testHostConnection(baseURLString: String, remoteURLString: String? = nil, useTLS: Bool, token: String) async -> Result<(BridgeHealthResponse, Int), Error> {
        let probe = HostProfile(
            name: "probe",
            baseURLString: baseURLString,
            remoteURLString: remoteURLString,
            useTLS: useTLS
        )
        let endpoints = probe.probeEndpoints
        guard !endpoints.isEmpty else {
            return .failure(AntigravityAPIError.invalidEndpoint)
        }
        var lastErr: Error = AntigravityAPIError.invalidEndpoint
        for ep in endpoints {
            do {
                let result = try await apiClient.checkHealth(baseURL: ep.url, token: token, timeout: ep.isRemote ? 5.0 : 2.5)
                return .success(result)
            } catch {
                lastErr = error
            }
        }
        return .failure(lastErr)
    }

    func testSingleEndpoint(url: URL, token: String, timeout: TimeInterval) async -> Result<(BridgeHealthResponse, Int), Error> {
        do {
            let result = try await apiClient.checkHealth(baseURL: url, token: token, timeout: timeout)
            return .success(result)
        } catch {
            return .failure(error)
        }
    }

    func refreshConversations(includeArchived: Bool = true, silent: Bool = false) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            conversationsError = nil
            return
        }
        let gen = connectionGeneration
        let targetHostId = host.id
        if !silent && conversations.isEmpty {
            isLoadingConversations = true
        }
        if !silent {
            conversationsError = nil
        }
        defer {
            if selectedHostId == targetHostId && gen == connectionGeneration {
                isLoadingConversations = false
            }
        }
        let authToken = token(for: host)
        do {
            let response = try await apiClient.listConversations(
                baseURL: baseURL,
                token: authToken,
                request: ListConversationsRequest(pageSize: 60, includeArchived: includeArchived)
            )
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            let incoming = response.conversations ?? []
            let normalizedToken = (response.nextPageToken?.isEmpty == false) ? response.nextPageToken : nil

            let merged: [RemoteConversation]
            if silent && loadedExtraConversationPages {
                let incomingIds = Set(incoming.map(\.id))
                let extraTail = conversations.filter { !incomingIds.contains($0.id) }
                merged = incoming + extraTail
            } else {
                merged = incoming
                nextConversationsPageToken = normalizedToken
                loadedExtraConversationPages = false
            }

            if merged != conversations {
                conversations = merged
            }
            if activeConversationId == nil, let first = conversations.first(where: { !$0.isArchived }) ?? conversations.first {
                activeConversationId = first.id
            }
            if !directHealth.isConnected {
                directHealth = .connected(latencyMs: nil)
            }
            if projects.isEmpty {
                Task { await self.refreshProjects(force: false, silent: true) }
            }
        } catch {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            if !silent {
                conversationsError = error.localizedDescription
            }
        }
    }

    func loadMoreConversations(includeArchived: Bool = true) async {
        guard !isLoadingMoreConversations,
              let pageToken = nextConversationsPageToken,
              !pageToken.isEmpty,
              let host = selectedHost,
              let baseURL = effectiveBaseURL else {
            return
        }
        let gen = connectionGeneration
        let targetHostId = host.id
        isLoadingMoreConversations = true
        defer {
            if selectedHostId == targetHostId && gen == connectionGeneration {
                isLoadingMoreConversations = false
            }
        }
        let authToken = token(for: host)
        do {
            let response = try await apiClient.listConversations(
                baseURL: baseURL,
                token: authToken,
                request: ListConversationsRequest(pageSize: 60, pageToken: pageToken, includeArchived: includeArchived)
            )
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            let incoming = response.conversations ?? []
            let existingIds = Set(conversations.map(\.id))
            let uniqueNew = incoming.filter { !existingIds.contains($0.id) }
            if !uniqueNew.isEmpty {
                conversations.append(contentsOf: uniqueNew)
                loadedExtraConversationPages = true
            }
            let nextToken = (response.nextPageToken?.isEmpty == false) ? response.nextPageToken : nil
            nextConversationsPageToken = (nextToken == pageToken) ? nil : nextToken
        } catch {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            showBanner("加载更多会话失败：\(error.localizedDescription)")
        }
    }

    func createConversation(
        title: String?,
        projectId: String?,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel = .neon,
        initialPrompt: String?,
        initialAttachments: [PendingComposerAttachment] = []
    ) async -> RemoteConversation? {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            showBanner("暂未连接到电脑，请确认电脑端服务正在运行")
            return nil
        }
        let authToken = token(for: host)
        let cleanTitle = title?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanProject = projectId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanPrompt = initialPrompt?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedModelId = model.resolvedModelID(effort: effort, orchestratorPlanner: orchestratorPlanner)

        let req = CreateConversationRequest(
            projectId: (cleanProject?.isEmpty == false) ? cleanProject : nil,
            title: (cleanTitle?.isEmpty == false) ? cleanTitle : nil,
            model: resolvedModelId,
            tags: nil,
            prompt: nil
        )

        let gen = connectionGeneration
        let targetHostId = host.id
        do {
            let created = try await apiClient.createConversation(baseURL: baseURL, token: authToken, request: req)
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return nil }
            conversations.insert(created, at: 0)
            activeConversationId = created.id
            if (cleanPrompt?.isEmpty == false) || !initialAttachments.isEmpty {
                sendNativeMessage(
                    cleanPrompt ?? "",
                    in: created.id,
                    model: model,
                    effort: effort,
                    orchestratorPlanner: orchestratorPlanner,
                    attachments: initialAttachments
                )
            }
            return created
        } catch {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return nil }
            showBanner(error.localizedDescription)
            return nil
        }
    }

    func updateConversationAnnotations(
        conversationId: String,
        title: String? = nil,
        pinned: Bool? = nil,
        starred: Bool? = nil,
        archived: Bool? = nil
    ) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        let authToken = token(for: host)
        let patch = ConversationAnnotations(
            title: title,
            tags: nil,
            archived: archived,
            pinned: pinned,
            starred: starred,
            conversationGroupId: nil
        )
        do {
            let updated = try await apiClient.updateConversation(
                baseURL: baseURL,
                token: authToken,
                conversationId: conversationId,
                annotations: patch
            )
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            if let idx = conversations.firstIndex(where: { $0.id == conversationId }) {
                conversations[idx] = updated
            }
        } catch {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            showBanner(error.localizedDescription)
        }
    }

    func deleteConversation(_ conversationId: String) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        let authToken = token(for: host)
        cancelNativeStream(for: conversationId)
        do {
            try await apiClient.deleteConversation(baseURL: baseURL, token: authToken, conversationId: conversationId)
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            conversations.removeAll { $0.id == conversationId }
            if let oldMsgs = messagesByConversation.removeValue(forKey: conversationId) {
                for m in oldMsgs {
                    pendingAttachmentsByMessageId.removeValue(forKey: m.id)
                }
            }
            projectNameByConversation.removeValue(forKey: conversationId)
            historyErrorByConversation.removeValue(forKey: conversationId)
            historyETagByConversation.removeValue(forKey: conversationId)
            historyLoadToken.removeValue(forKey: conversationId)
            lastHistorySyncAtByConversation.removeValue(forKey: conversationId)
            lastTelemetrySyncAtByConversation.removeValue(forKey: conversationId)
            telemetryByConversation.removeValue(forKey: conversationId)
            detectedModelByConversation.removeValue(forKey: conversationId)
            if activeConversationId == conversationId {
                activeConversationId = conversations.first?.id
            }
        } catch {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            showBanner(error.localizedDescription)
        }
    }

    func isLoadingHistory(for conversationId: String) -> Bool {
        loadingHistoryConversationIds.contains(conversationId)
    }

    func historyError(for conversationId: String) -> String? {
        historyErrorByConversation[conversationId]
    }

    func loadConversationHistory(for conversationId: String, force: Bool = false) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            if (messagesByConversation[conversationId] ?? []).isEmpty {
                historyErrorByConversation[conversationId] = "暂未连接到电脑，请先检查主机连接状态"
            }
            return
        }
        if historyLoadToken[conversationId] != nil && !force {
            return
        }
        let gen = connectionGeneration
        let targetHostId = host.id
        let loadToken = UUID()
        let isFirstLoad = (messagesByConversation[conversationId] ?? []).isEmpty
        historyLoadToken[conversationId] = loadToken
        if isFirstLoad || force {
            historyErrorByConversation.removeValue(forKey: conversationId)
        }
        if isFirstLoad {
            loadingHistoryConversationIds.insert(conversationId)
        }
        defer {
            if historyLoadToken[conversationId] == loadToken {
                historyLoadToken.removeValue(forKey: conversationId)
                loadingHistoryConversationIds.remove(conversationId)
            }
        }
        let authToken = token(for: host)
        let knownETag = (isFirstLoad || force) ? nil : historyETagByConversation[conversationId]
        do {
            let fetchResult = try await apiClient.fetchHistoryConditional(
                baseURL: baseURL,
                token: authToken,
                conversationId: conversationId,
                knownETag: knownETag
            )
            guard selectedHostId == targetHostId,
                  gen == connectionGeneration,
                  historyLoadToken[conversationId] == loadToken else {
                return
            }
            lastHistorySyncAtByConversation[conversationId] = Date()
            historyErrorByConversation.removeValue(forKey: conversationId)

            let response: BridgeHistoryResponse
            switch fetchResult {
            case .notModified:
                return
            case .updated(let decoded, let newETag):
                if let newETag, !newETag.isEmpty {
                    historyETagByConversation[conversationId] = newETag
                }
                response = decoded
            }

            if let pName = response.projectName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !pName.isEmpty,
               UUID(uuidString: pName) == nil {
                projectNameByConversation[conversationId] = pName
            }
            if let pId = response.projectId?.trimmingCharacters(in: .whitespacesAndNewlines),
               !pId.isEmpty,
               let idx = conversations.firstIndex(where: { $0.id == conversationId }) {
                var meta = conversations[idx].metadata ?? ConversationMetadata()
                if meta.projectId != pId {
                    meta.projectId = pId
                    conversations[idx].metadata = meta
                }
            }
            if let idx = conversations.firstIndex(where: { $0.id == conversationId }) {
                var st = conversations[idx].state ?? ConversationState()
                var changedSt = false
                if let am = response.activityMode, st.activityMode != am {
                    st.activityMode = am
                    changedSt = true
                }
                if let nd = response.needsDecision, st.needsDecision != nd {
                    st.needsDecision = nd
                    changedSt = true
                }
                if let bg = response.backgroundTaskCount, st.backgroundTaskCount != bg {
                    st.backgroundTaskCount = bg
                    changedSt = true
                }
                if let lbl = response.attentionLabel ?? response.standbySummary, st.attentionLabel != lbl {
                    st.attentionLabel = lbl
                    changedSt = true
                }
                if let ak = response.attentionKind, st.attentionKind != ak {
                    st.attentionKind = ak
                    changedSt = true
                }
                if changedSt {
                    conversations[idx].state = st
                }
            }

            if !streamingConversationIds.contains(conversationId) {
                let currentLocal = messagesByConversation[conversationId] ?? []
                let localConfirmedUserCount = currentLocal.filter { msg in
                    msg.role == .user && msg.deliveryStatus != .sending && msg.deliveryStatus != .failed && msg.deliveryStatus != .queued
                }.count
                let pendingOrFailed = currentLocal.filter { msg in
                    msg.role == .user && (msg.deliveryStatus == .sending || msg.deliveryStatus == .failed || msg.deliveryStatus == .queued)
                }

                let serverClientIds = Set(response.messages.compactMap(\.clientMessageId).filter { !$0.isEmpty })
                let serverUsers = response.messages.filter { $0.role == .user }
                // 仅比对末尾新增的用户消息或显式 clientMessageId，不再用全局历史 Set 误吞「继续」「好的」等重复短语
                var unmatchedNewServerUsers: [String] = {
                    if serverUsers.count > localConfirmedUserCount {
                        return Array(serverUsers.dropFirst(localConfirmedUserCount)).map(\.content)
                    }
                    return []
                }()

                let remainingLocal = pendingOrFailed.filter { msg in
                    if msg.deliveryStatus == .failed {
                        return true
                    }
                    if let cmid = msg.clientMessageId, !cmid.isEmpty, serverClientIds.contains(cmid) {
                        return false
                    }
                    if let matchIdx = unmatchedNewServerUsers.firstIndex(of: msg.content) {
                        unmatchedNewServerUsers.remove(at: matchIdx)
                        return false
                    }
                    // 纯图片/附件无文本消息：当服务端新增了含媒体的用户消息时按基线消重，杜绝永久双份幽灵气泡
                    if msg.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !msg.media.isEmpty {
                        if let emptyIdx = unmatchedNewServerUsers.firstIndex(where: { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
                            unmatchedNewServerUsers.remove(at: emptyIdx)
                            return false
                        }
                    }
                    return true
                }
                var merged = response.messages + remainingLocal
                // 若会话当前并未运行，强制收敛任何残留流式标记，避免历史消息误亮蓝点
                if response.runState?.isActive != true {
                    for idx in merged.indices {
                        if merged[idx].isStreaming { merged[idx].isStreaming = false }
                        if merged[idx].isThinkingActive { merged[idx].isThinkingActive = false }
                        if merged[idx].isWorkingPlaceholder { merged[idx].isWorkingPlaceholder = false }
                        for sIdx in merged[idx].timelineSegments.indices where merged[idx].timelineSegments[sIdx].isActive == true {
                            merged[idx].timelineSegments[sIdx].isActive = false
                        }
                    }
                }
                if messagesByConversation[conversationId] != merged {
                    messagesByConversation[conversationId] = merged
                }
            }
            if let serverTitle = response.title?.trimmingCharacters(in: .whitespacesAndNewlines), !serverTitle.isEmpty {
                if let idx = conversations.firstIndex(where: { $0.id == conversationId }) {
                    var ann = conversations[idx].annotations ?? ConversationAnnotations()
                    if ann.title != serverTitle {
                        ann.title = serverTitle
                        conversations[idx].annotations = ann
                    }
                }
            }
            if let rs = response.runState {
                updateConversationRunState(conversationId: conversationId, state: rs, touchUpdateTime: false)
            }
            if let detected = Self.resolveDetectedModel(from: response) {
                if detectedModelByConversation[conversationId] != detected {
                    detectedModelByConversation[conversationId] = detected
                }
            }
        } catch is CancellationError {
            return
        } catch {
            guard selectedHostId == targetHostId,
                  gen == connectionGeneration,
                  historyLoadToken[conversationId] == loadToken else {
                return
            }
            if (messagesByConversation[conversationId] ?? []).isEmpty {
                historyErrorByConversation[conversationId] = error.localizedDescription
            } else if force {
                showBanner("刷新对话失败：\(error.localizedDescription)")
            }
        }
    }

    func detectedModel(for conversationId: String) -> ConversationDetectedModel? {
        detectedModelByConversation[conversationId]
    }

    private static func resolveDetectedModel(from response: BridgeHistoryResponse) -> ConversationDetectedModel? {
        let isOrch = response.isOrchestrator == true || response.activeModel == "orchestrator"
        let rawModel = response.activeModel ?? (isOrch ? "orchestrator" : nil)
        guard let rawModel, !rawModel.isEmpty else { return nil }

        let model: AntigravityModel = isOrch ? .orchestrator : (AntigravityModel.fromBridgeIdentifier(rawModel) ?? .gemini4Neon)
        let effort: ThinkingEffortLevel = {
            switch (response.activeEffort ?? "").lowercased() {
            case "low": return .low
            case "medium": return .medium
            case "xhigh", "extra": return .extra
            default: return .high
            }
        }()
        let planner: OrchestratorPlannerModel = {
            switch (response.orchestratorPlanner ?? "").lowercased() {
            case "carbon": return .carbon
            case "argon": return .argon
            default: return .neon
            }
        }()
        return ConversationDetectedModel(
            model: model,
            effort: model.clampedEffort(effort, orchestratorPlanner: planner),
            orchestratorPlanner: planner,
            isOrchestrator: isOrch,
            displayLabel: response.activeModelLabel
        )
    }

    func telemetry(for conversationId: String) -> ConversationTelemetry? {
        telemetryByConversation[conversationId]
    }

    func loadConversationTelemetry(for conversationId: String) async {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let gen = connectionGeneration
        let targetHostId = host.id
        let authToken = token(for: host)
        if let result = try? await apiClient.fetchConversationTelemetry(baseURL: baseURL, token: authToken, conversationId: conversationId) {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return }
            telemetryByConversation[conversationId] = result
            lastTelemetrySyncAtByConversation[conversationId] = Date()
        }
    }

    // MARK: - File Preview, Diff Review & Media Loading

    func fetchFilePreview(uri: String, startLine: Int? = nil, endLine: Int? = nil) async throws -> FilePreviewResponse {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        return try await apiClient.fetchFilePreview(
            baseURL: baseURL,
            token: token(for: host),
            uri: uri,
            startLine: startLine,
            endLine: endLine
        )
    }

    func fetchTurnDiff(conversationId: String, stepIndex: Int, fileUri: String) async throws -> DiffDocumentResponse {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        return try await apiClient.fetchTurnDiff(
            baseURL: baseURL,
            token: token(for: host),
            conversationId: conversationId,
            stepIndex: stepIndex,
            fileUri: fileUri
        )
    }

    func fetchStepDiff(conversationId: String, stepIndex: Int, fileUri: String? = nil) async throws -> DiffDocumentResponse {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        return try await apiClient.fetchStepDiff(
            baseURL: baseURL,
            token: token(for: host),
            conversationId: conversationId,
            stepIndex: stepIndex,
            fileUri: fileUri
        )
    }

    // MARK: - Media LRU Byte-Bounded Cache (48MB Cap)

    private func cachedMedia(forKey key: String) -> Data? {
        guard let data = mediaCache[key] else { return nil }
        if let idx = mediaCacheOrder.firstIndex(of: key) {
            mediaCacheOrder.remove(at: idx)
            mediaCacheOrder.append(key)
        }
        return data
    }

    private func storeMedia(_ data: Data, forKey key: String) {
        guard !data.isEmpty, data.count <= Self.maxMediaCacheBytes else { return }
        if let existing = mediaCache.removeValue(forKey: key) {
            mediaCacheTotalBytes = max(0, mediaCacheTotalBytes - existing.count)
            if let idx = mediaCacheOrder.firstIndex(of: key) {
                mediaCacheOrder.remove(at: idx)
            }
        }
        mediaCache[key] = data
        mediaCacheOrder.append(key)
        mediaCacheTotalBytes += data.count

        while mediaCacheTotalBytes > Self.maxMediaCacheBytes, !mediaCacheOrder.isEmpty {
            let evictedKey = mediaCacheOrder.removeFirst()
            if let evicted = mediaCache.removeValue(forKey: evictedKey) {
                mediaCacheTotalBytes = max(0, mediaCacheTotalBytes - evicted.count)
            }
        }
    }

    private func clearMediaCache() {
        mediaCache.removeAll(keepingCapacity: false)
        mediaCacheOrder.removeAll(keepingCapacity: false)
        mediaCacheTotalBytes = 0
    }

    func fetchMediaData(uri: String) async -> Data? {
        if let cached = cachedMedia(forKey: uri) {
            return cached
        }
        if let directURL = URL(string: uri),
           let scheme = directURL.scheme?.lowercased(),
           scheme == "http" || scheme == "https" {
            if let (data, resp) = try? await URLSession.shared.data(from: directURL),
               let http = resp as? HTTPURLResponse,
               (200...299).contains(http.statusCode),
               !data.isEmpty {
                storeMedia(data, forKey: uri)
                return data
            }
            return nil
        }
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return nil }
        let gen = connectionGeneration
        let targetHostId = host.id
        if let data = try? await apiClient.fetchMediaData(baseURL: baseURL, token: token(for: host), uri: uri) {
            guard selectedHostId == targetHostId && gen == connectionGeneration else { return nil }
            storeMedia(data, forKey: uri)
            return data
        }
        return nil
    }

    func fetchConversationMessagesSnapshot(for conversationId: String) async throws -> [ChatMessage] {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else {
            throw AntigravityAPIError.networkFailure("尚未连接到电脑")
        }
        let resp = try await apiClient.fetchHistory(baseURL: baseURL, token: token(for: host), conversationId: conversationId)
        return resp.messages
    }

    // MARK: - Native Streaming Chat

    func messages(for conversationId: String) -> [ChatMessage] {
        messagesByConversation[conversationId] ?? []
    }

    func isStreaming(conversationId: String) -> Bool {
        streamingConversationIds.contains(conversationId)
    }

    func sendNativeMessage(
        _ text: String,
        in conversationId: String,
        model: AntigravityModel? = nil,
        effort: ThinkingEffortLevel? = nil,
        orchestratorPlanner: OrchestratorPlannerModel? = nil,
        attachments: [PendingComposerAttachment] = []
    ) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty || !attachments.isEmpty else { return }
        guard selectedHost != nil else {
            showBanner("暂未连接到电脑，请确认电脑端服务正在运行")
            return
        }

        let activeModel = model ?? preferences.defaultModel
        let activePlanner = orchestratorPlanner ?? preferences.defaultOrchestratorPlanner
        let activeEffort = activeModel.clampedEffort(effort ?? preferences.defaultEffort, orchestratorPlanner: activePlanner)

        let isRemoteRunning = conversations.first(where: { $0.id == conversationId })?.runState.isActive == true
        let shouldQueue = streamingConversationIds.contains(conversationId) || isRemoteRunning

        detectedModelByConversation[conversationId] = ConversationDetectedModel(
            model: activeModel,
            effort: activeEffort,
            orchestratorPlanner: activePlanner,
            isOrchestrator: activeModel == .orchestrator,
            displayLabel: activeModel == .orchestrator ? "Orchestrator (\(activePlanner.shortTitle))" : activeModel.shortTitle
        )

        // 先把本地待发图片写入受控 LRU mediaCache，立即在用户气泡上方预览无闪烁
        var optimisticMedia: [UserMediaItem] = []
        for att in attachments {
            let localKey = "pending://\(att.id.uuidString)/\(att.fileName)"
            if att.isImage {
                storeMedia(att.data, forKey: localKey)
            }
            optimisticMedia.append(UserMediaItem(
                id: att.id.uuidString,
                uri: localKey,
                mimeType: att.mimeType,
                description: att.fileName
            ))
        }

        let userId = UUID().uuidString
        let clientMessageId = UUID().uuidString
        if !attachments.isEmpty {
            pendingAttachmentsByMessageId[userId] = attachments
        }

        let userMsg = ChatMessage(
            id: userId,
            role: .user,
            content: trimmed,
            deliveryStatus: shouldQueue ? .queued : .sending,
            sendModel: activeModel,
            sendEffort: activeEffort,
            sendOrchestratorPlanner: activePlanner,
            media: optimisticMedia,
            clientMessageId: clientMessageId
        )

        var list = messagesByConversation[conversationId] ?? []
        list.append(userMsg)
        messagesByConversation[conversationId] = list

        if shouldQueue {
            dispatchQueuedMessage(
                conversationId: conversationId,
                userMessageId: userId,
                clientMessageId: clientMessageId,
                prompt: trimmed,
                model: activeModel,
                effort: activeEffort,
                orchestratorPlanner: activePlanner,
                attachments: attachments
            )
        } else {
            dispatchUserMessageStream(
                conversationId: conversationId,
                userMessageId: userId,
                clientMessageId: clientMessageId,
                prompt: trimmed,
                model: activeModel,
                effort: activeEffort,
                orchestratorPlanner: activePlanner,
                attachments: attachments
            )
        }
    }

    private func uploadPendingAttachments(
        _ attachments: [PendingComposerAttachment],
        conversationId: String,
        baseURL: URL,
        token: String
    ) async throws -> [UploadedAttachmentRef] {
        guard !attachments.isEmpty else { return [] }
        var uploaded: [UploadedAttachmentRef] = []
        for att in attachments {
            let ref = try await apiClient.uploadAttachment(
                baseURL: baseURL,
                token: token,
                conversationId: conversationId,
                fileName: att.fileName,
                mimeType: att.mimeType,
                data: att.data
            )
            if att.isImage {
                storeMedia(att.data, forKey: ref.uri)
            }
            uploaded.append(ref)
        }
        return uploaded
    }

    private func dispatchQueuedMessage(
        conversationId: String,
        userMessageId: String,
        clientMessageId: String,
        prompt: String,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel,
        attachments: [PendingComposerAttachment]
    ) {
        let resolvedModelId = model.resolvedModelID(effort: effort, orchestratorPlanner: orchestratorPlanner)
        let displayModelLabel = model.displaySummary(effort: effort, orchestratorPlanner: orchestratorPlanner)
        let gen = connectionGeneration
        let targetHostId = selectedHostId

        Task { [weak self] in
            guard let self else { return }
            guard let host = self.selectedHost, host.id == targetHostId, let baseURL = self.effectiveBaseURL else {
                self.mutateMessage(conversationId: conversationId, messageId: userMessageId) { $0.deliveryStatus = .failed }
                self.showBanner("主机通道暂不可达")
                return
            }
            let authToken = self.token(for: host)
            do {
                let uploaded = try await self.uploadPendingAttachments(
                    attachments,
                    conversationId: conversationId,
                    baseURL: baseURL,
                    token: authToken
                )
                guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                if !uploaded.isEmpty {
                    self.mutateMessage(conversationId: conversationId, messageId: userMessageId) { msg in
                        msg.media = uploaded.map { UserMediaItem(id: $0.id, uri: $0.uri, mimeType: $0.mimeType, description: $0.fileName) }
                    }
                }
                try await self.apiClient.enqueueMessage(
                    baseURL: baseURL,
                    token: authToken,
                    conversationId: conversationId,
                    prompt: prompt,
                    model: resolvedModelId,
                    permissionPreset: self.preferences.permissionPreset.rawValue,
                    clientMessageId: clientMessageId,
                    attachments: uploaded
                )
                guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                self.pendingAttachmentsByMessageId.removeValue(forKey: userMessageId)
                self.showBanner("已插队发送，AI 将在当前步骤后立即处理")

                // 若桌面端正在运行但本机尚未附着 SSE 流，自动以 resumeOnly=true 附着实时接收后续回合
                if !self.streamingConversationIds.contains(conversationId) {
                    self.attachToRunningStream(
                        conversationId: conversationId,
                        modelId: resolvedModelId,
                        displayModelLabel: displayModelLabel
                    )
                }
            } catch {
                guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                self.mutateMessage(conversationId: conversationId, messageId: userMessageId) { $0.deliveryStatus = .failed }
                self.showBanner("发送失败：\(error.localizedDescription)")
            }
        }
    }

    private func attachToRunningStream(
        conversationId: String,
        modelId: String,
        displayModelLabel: String
    ) {
        guard !streamingConversationIds.contains(conversationId) else { return }
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }

        var list = messagesByConversation[conversationId] ?? []
        // 运行中旧轮次的助手占位气泡应插在尾部待处理的排队/发送中用户气泡之前，保证时间线顺序正确
        var insertIndex = list.count
        while insertIndex > 0 {
            let prev = list[insertIndex - 1]
            if prev.role == .user && (prev.deliveryStatus == .queued || prev.deliveryStatus == .sending) {
                insertIndex -= 1
            } else {
                break
            }
        }

        // 仅当插入位置前已经是活跃/流式中的助手消息时才复用，绝不误追加到上一轮已完成的历史回答
        let assistantId: String
        if insertIndex > 0,
           list[insertIndex - 1].role == .assistant,
           (list[insertIndex - 1].isStreaming || list[insertIndex - 1].isWorkingPlaceholder || list[insertIndex - 1].isThinkingActive) {
            let existingIdx = insertIndex - 1
            assistantId = list[existingIdx].id
            list[existingIdx].isStreaming = true
            if list[existingIdx].modelLabel == nil {
                list[existingIdx].modelLabel = displayModelLabel
            }
        } else {
            let newId = UUID().uuidString
            assistantId = newId
            let assistantMsg = ChatMessage(
                id: newId,
                role: .assistant,
                content: "",
                thinking: "",
                isThinkingActive: false,
                isStreaming: true,
                modelLabel: displayModelLabel,
                isWorkingPlaceholder: true
            )
            list.insert(assistantMsg, at: insertIndex)
        }
        messagesByConversation[conversationId] = list

        streamingConversationIds.insert(conversationId)
        updateConversationRunState(conversationId: conversationId, state: .running, touchUpdateTime: false)

        let streamToken = UUID()
        let gen = connectionGeneration
        let targetHostId = host.id
        let authToken = token(for: host)
        activeStreamTokens[conversationId] = streamToken
        activeStreamTasks[conversationId]?.cancel()
        activeStreamTasks[conversationId] = Task { [weak self] in
            guard let self else { return }
            var currentAssistantId = assistantId
            var lastError: Error?

            let stream = self.streamClient.streamMessage(
                baseURL: baseURL,
                token: authToken,
                conversationId: conversationId,
                prompt: "",
                model: modelId,
                permissionPreset: self.preferences.permissionPreset.rawValue,
                clientMessageId: UUID().uuidString,
                resumeOnly: true,
                attachments: []
            )

            do {
                for try await event in stream {
                    guard self.selectedHostId == targetHostId,
                          self.connectionGeneration == gen,
                          self.activeStreamTokens[conversationId] == streamToken else {
                        break
                    }
                    if event.type == "stream_connected" { continue }
                    await self.applyStreamEvent(
                        event,
                        conversationId: conversationId,
                        currentAssistantMessageId: &currentAssistantId,
                        defaultModelLabel: displayModelLabel
                    )
                }
            } catch is CancellationError {
                lastError = CancellationError()
            } catch {
                lastError = error
            }

            guard self.selectedHostId == targetHostId,
                  self.connectionGeneration == gen,
                  self.activeStreamTokens[conversationId] == streamToken else {
                return
            }

            self.flushStreamDeltaBuffer(for: conversationId)

            if lastError is CancellationError {
                self.finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: currentAssistantId, error: nil)
            } else if let err = lastError {
                self.finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: currentAssistantId, error: err.localizedDescription)
            } else {
                self.finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: currentAssistantId, error: nil)
            }

            self.streamingConversationIds.remove(conversationId)
            self.activeStreamTasks.removeValue(forKey: conversationId)
            self.activeStreamTokens.removeValue(forKey: conversationId)
            self.updateConversationRunState(conversationId: conversationId, state: .idle, touchUpdateTime: false)

            await self.loadConversationHistory(for: conversationId, force: true)
            await self.loadConversationTelemetry(for: conversationId)
            await self.refreshConversations(includeArchived: true, silent: true)
            await self.refreshStudioOverview(force: false, silent: true)
        }
    }

    func retryFailedMessage(conversationId: String, userMessageId: String) {
        guard var list = messagesByConversation[conversationId],
              let idx = list.firstIndex(where: { $0.id == userMessageId }) else { return }

        let isRemoteRunning = conversations.first(where: { $0.id == conversationId })?.runState.isActive == true
        let shouldQueue = streamingConversationIds.contains(conversationId) || isRemoteRunning

        let target = list[idx]
        list.remove(at: idx)
        var retried = target
        let retryClientId = UUID().uuidString
        retried.clientMessageId = retryClientId
        retried.deliveryStatus = shouldQueue ? .queued : .sending
        retried.createdAt = Date()
        list.append(retried)
        messagesByConversation[conversationId] = list

        let activeModel = retried.sendModel ?? preferences.defaultModel
        let activePlanner = retried.sendOrchestratorPlanner ?? preferences.defaultOrchestratorPlanner
        let activeEffort = activeModel.clampedEffort(retried.sendEffort ?? preferences.defaultEffort, orchestratorPlanner: activePlanner)
        let cachedAttachments = pendingAttachmentsByMessageId[retried.id] ?? []

        if shouldQueue {
            dispatchQueuedMessage(
                conversationId: conversationId,
                userMessageId: retried.id,
                clientMessageId: retryClientId,
                prompt: retried.content,
                model: activeModel,
                effort: activeEffort,
                orchestratorPlanner: activePlanner,
                attachments: cachedAttachments
            )
        } else {
            dispatchUserMessageStream(
                conversationId: conversationId,
                userMessageId: retried.id,
                clientMessageId: retryClientId,
                prompt: retried.content,
                model: activeModel,
                effort: activeEffort,
                orchestratorPlanner: activePlanner,
                attachments: cachedAttachments
            )
        }
    }

    private func dispatchUserMessageStream(
        conversationId: String,
        userMessageId: String,
        clientMessageId: String,
        prompt: String,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel,
        attachments: [PendingComposerAttachment] = []
    ) {
        let resolvedModelId = model.resolvedModelID(effort: effort, orchestratorPlanner: orchestratorPlanner)
        let displayModelLabel = model.displaySummary(effort: effort, orchestratorPlanner: orchestratorPlanner)
        let assistantId = UUID().uuidString
        let assistantMsg = ChatMessage(
            id: assistantId,
            role: .assistant,
            content: "",
            thinking: "",
            isThinkingActive: false,
            isStreaming: true,
            modelLabel: displayModelLabel,
            isWorkingPlaceholder: true
        )

        var list = messagesByConversation[conversationId] ?? []
        list.append(assistantMsg)
        messagesByConversation[conversationId] = list

        streamingConversationIds.insert(conversationId)
        updateConversationRunState(conversationId: conversationId, state: .running, touchUpdateTime: true)

        let streamToken = UUID()
        let gen = connectionGeneration
        let targetHostId = selectedHostId
        activeStreamTokens[conversationId] = streamToken
        activeStreamTasks[conversationId]?.cancel()
        activeStreamTasks[conversationId] = Task { [weak self] in
            guard let self else { return }
            var currentAssistantId = assistantId

            // 1. 缓冲期探测与通道切换：若当前离线或无有效 URL，给予最多 2 轮静默缓冲尝试
            if !self.directHealth.isConnected || self.effectiveBaseURL == nil {
                for waitAttempt in 0..<2 {
                    if Task.isCancelled || self.selectedHostId != targetHostId || self.connectionGeneration != gen { break }
                    await self.connectActiveHost(silent: true)
                    if self.directHealth.isConnected && self.effectiveBaseURL != nil {
                        break
                    }
                    if waitAttempt == 0 {
                        try? await Task.sleep(for: .milliseconds(1500))
                    }
                }
            }

            var didConfirmDelivery = false
            var lastError: Error?
            var uploadedRefs: [UploadedAttachmentRef] = []

            for dispatchAttempt in 0..<2 {
                if Task.isCancelled || self.selectedHostId != targetHostId || self.connectionGeneration != gen || self.activeStreamTokens[conversationId] != streamToken { break }
                guard let host = self.selectedHost, host.id == targetHostId, let baseURL = self.effectiveBaseURL else {
                    lastError = AntigravityAPIError.networkFailure("主机通道暂不可达")
                    if dispatchAttempt == 0 {
                        try? await Task.sleep(for: .milliseconds(1800))
                        await self.connectActiveHost(silent: true)
                        continue
                    }
                    break
                }

                let authToken = self.token(for: host)
                if !attachments.isEmpty && uploadedRefs.isEmpty {
                    do {
                        uploadedRefs = try await self.uploadPendingAttachments(
                            attachments,
                            conversationId: conversationId,
                            baseURL: baseURL,
                            token: authToken
                        )
                        guard self.selectedHostId == targetHostId, self.connectionGeneration == gen, self.activeStreamTokens[conversationId] == streamToken else { break }
                        self.mutateMessage(conversationId: conversationId, messageId: userMessageId) { msg in
                            msg.media = uploadedRefs.map {
                                UserMediaItem(id: $0.id, uri: $0.uri, mimeType: $0.mimeType, description: $0.fileName)
                            }
                        }
                    } catch {
                        lastError = error
                        if dispatchAttempt == 0 {
                            try? await Task.sleep(for: .milliseconds(1200))
                            await self.connectActiveHost(silent: true)
                            continue
                        }
                        break
                    }
                }

                let stream = self.streamClient.streamMessage(
                    baseURL: baseURL,
                    token: authToken,
                    conversationId: conversationId,
                    prompt: prompt,
                    model: resolvedModelId,
                    permissionPreset: self.preferences.permissionPreset.rawValue,
                    clientMessageId: clientMessageId,
                    attachments: uploadedRefs
                )

                do {
                    for try await event in stream {
                        guard self.selectedHostId == targetHostId, self.connectionGeneration == gen, self.activeStreamTokens[conversationId] == streamToken else { break }
                        if !didConfirmDelivery {
                            didConfirmDelivery = true
                            self.pendingAttachmentsByMessageId.removeValue(forKey: userMessageId)
                            self.mutateMessage(conversationId: conversationId, messageId: userMessageId) { msg in
                                msg.deliveryStatus = .sent
                            }
                        }
                        if event.type == "stream_connected" {
                            continue
                        }
                        await self.applyStreamEvent(
                            event,
                            conversationId: conversationId,
                            currentAssistantMessageId: &currentAssistantId,
                            defaultModelLabel: displayModelLabel
                        )
                    }
                    lastError = nil
                    break
                } catch is CancellationError {
                    lastError = CancellationError()
                    break
                } catch {
                    lastError = error
                    if !didConfirmDelivery && dispatchAttempt == 0 {
                        // 尚未确认送达：给予缓冲期重新探测局域网/公网通道并以同一 clientMessageId 补发
                        try? await Task.sleep(for: .milliseconds(2000))
                        await self.connectActiveHost(silent: true)
                        continue
                    }
                    break
                }
            }

            // 校验 streamToken 归属，防止旧流收尾覆盖新流状态
            guard self.selectedHostId == targetHostId, self.connectionGeneration == gen, self.activeStreamTokens[conversationId] == streamToken else {
                return
            }

            self.flushStreamDeltaBuffer(for: conversationId)

            if lastError is CancellationError {
                if !didConfirmDelivery {
                    self.mutateMessage(conversationId: conversationId, messageId: userMessageId) { msg in
                        if msg.deliveryStatus == .sending {
                            msg.deliveryStatus = .failed
                        }
                    }
                    self.removeEmptyAssistantPlaceholder(conversationId: conversationId, assistantMessageId: currentAssistantId)
                }
                self.finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: currentAssistantId, error: nil)
            } else if let err = lastError, !didConfirmDelivery {
                // 未能送达：标记用户消息失败（气泡左侧感叹号可点击重发，保留待重发附件），并移除空占位助手气泡
                self.mutateMessage(conversationId: conversationId, messageId: userMessageId) { msg in
                    msg.deliveryStatus = .failed
                }
                self.removeEmptyAssistantPlaceholder(conversationId: conversationId, assistantMessageId: currentAssistantId)
                _ = err
            } else if let err = lastError {
                self.finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: currentAssistantId, error: err.localizedDescription)
            } else {
                self.finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: currentAssistantId, error: nil)
            }

            self.streamingConversationIds.remove(conversationId)
            self.activeStreamTasks.removeValue(forKey: conversationId)
            self.activeStreamTokens.removeValue(forKey: conversationId)
            self.updateConversationRunState(conversationId: conversationId, state: .idle, touchUpdateTime: false)
            if didConfirmDelivery {
                await self.loadConversationHistory(for: conversationId, force: true)
                await self.loadConversationTelemetry(for: conversationId)
                await self.refreshConversations(includeArchived: true, silent: true)
                await self.refreshStudioOverview(force: false, silent: true)
            }
        }
    }

    private func removeEmptyAssistantPlaceholder(conversationId: String, assistantMessageId: String) {
        guard var list = messagesByConversation[conversationId],
              let idx = list.firstIndex(where: { $0.id == assistantMessageId }) else {
            return
        }
        let msg = list[idx]
        let hasSubstantiveContent = !msg.content.isEmpty
            || !msg.thinking.isEmpty
            || !msg.toolCalls.isEmpty
            || !msg.timelineSegments.isEmpty
            || !msg.planSteps.isEmpty
            || !msg.approvals.isEmpty
            || !msg.artifacts.isEmpty
            || msg.turnDiff != nil
            || !(msg.errorMessage?.isEmpty ?? true)
        guard !hasSubstantiveContent else { return }
        list.remove(at: idx)
        messagesByConversation[conversationId] = list
    }

    func cancelNativeStream(for conversationId: String) {
        flushStreamDeltaBuffer(for: conversationId)
        activeStreamTasks[conversationId]?.cancel()
        activeStreamTasks.removeValue(forKey: conversationId)
        activeStreamTokens.removeValue(forKey: conversationId)
        streamingConversationIds.remove(conversationId)

        // 同步结束活跃助手与 compaction 消息，并将建连期尚未送达的 .sending 本地气泡标为 .failed（支持点击重发）
        if var list = messagesByConversation[conversationId] {
            var changed = false
            var emptyPlaceholderIds: Set<String> = []
            for idx in list.indices {
                if list[idx].role == .user && (list[idx].deliveryStatus == .sending || list[idx].deliveryStatus == .queued) {
                    list[idx].deliveryStatus = .failed
                    changed = true
                } else if list[idx].role == .assistant && (list[idx].isStreaming || list[idx].isThinkingActive || list[idx].isWorkingPlaceholder) {
                    list[idx].isStreaming = false
                    list[idx].isThinkingActive = false
                    list[idx].isWorkingPlaceholder = false
                    list[idx].focusText = nil
                    for sIdx in list[idx].timelineSegments.indices where list[idx].timelineSegments[sIdx].kind == "thinking" {
                        list[idx].timelineSegments[sIdx].isActive = false
                    }
                    if !list[idx].hasVisibleAssistantContent {
                        emptyPlaceholderIds.insert(list[idx].id)
                    }
                    changed = true
                } else if list[idx].role == .system && list[idx].systemKind == "compaction" && list[idx].isStreaming {
                    list[idx].isStreaming = false
                    changed = true
                }
            }
            if !emptyPlaceholderIds.isEmpty {
                list.removeAll { emptyPlaceholderIds.contains($0.id) }
                changed = true
            }
            if changed {
                messagesByConversation[conversationId] = list
            }
        }

        if let host = selectedHost, let baseURL = effectiveBaseURL {
            updateConversationRunState(conversationId: conversationId, state: .cancelling, touchUpdateTime: false)
            let authToken = token(for: host)
            let gen = connectionGeneration
            let targetHostId = host.id
            Task { [weak self] in
                guard let self else { return }
                do {
                    try await self.apiClient.cancelRun(baseURL: baseURL, token: authToken, conversationId: conversationId)
                    guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                    if !self.streamingConversationIds.contains(conversationId) {
                        self.updateConversationRunState(conversationId: conversationId, state: .idle, touchUpdateTime: false)
                    }
                } catch {
                    guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                    self.showBanner("停止请求未送达桌面端，正在同步真实状态…")
                    await self.refreshConversations(silent: true)
                    await self.loadConversationHistory(for: conversationId, force: true)
                }
            }
        } else {
            // 离线或无有效 URL 时立即复位 .idle，防止按钮卡死在「正在停止」
            updateConversationRunState(conversationId: conversationId, state: .idle, touchUpdateTime: false)
        }
    }

    func resolveApproval(conversationId: String, messageId: String, approvalId: String, decision: ApprovalDecision) {
        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let authToken = token(for: host)
        let gen = connectionGeneration
        let targetHostId = host.id

        mutateMessage(conversationId: conversationId, messageId: messageId) { msg in
            if let idx = msg.approvals.firstIndex(where: { $0.id == approvalId }) {
                msg.approvals[idx].decision = decision
            }
        }

        Task { [weak self] in
            guard let self else { return }
            @MainActor func rollbackApprovalDecision() {
                guard var list = self.messagesByConversation[conversationId] else { return }
                var mutated = false
                for mIdx in list.indices {
                    if let aIdx = list[mIdx].approvals.firstIndex(where: { $0.id == approvalId }) {
                        list[mIdx].approvals[aIdx].decision = nil
                        mutated = true
                    }
                }
                if mutated {
                    self.messagesByConversation[conversationId] = list
                }
            }

            do {
                let resp = try await self.apiClient.submitApproval(
                    baseURL: baseURL,
                    token: authToken,
                    conversationId: conversationId,
                    approvalId: approvalId,
                    decision: decision
                )
                guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                if resp.applied == false || resp.desktopRequired == true {
                    rollbackApprovalDecision()
                    self.showBanner(resp.message ?? "当前操作需在 Mac 桌面端完成确认")
                }
            } catch {
                guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
                rollbackApprovalDecision()
                self.showBanner("提交审批失败：\(error.localizedDescription)")
            }
        }
    }

    // MARK: - Stream Delta Coalescing Buffer (50ms Batching)

    private func enqueueStreamDelta(
        conversationId: String,
        assistantMessageId: String,
        op: PendingStreamDeltaOp
    ) {
        if let existing = streamDeltaBuffers[conversationId],
           existing.assistantMessageId != assistantMessageId {
            flushStreamDeltaBuffer(for: conversationId)
        }

        var buffer = streamDeltaBuffers[conversationId] ?? StreamDeltaBuffer(assistantMessageId: assistantMessageId)
        if let last = buffer.ops.last {
            switch (last, op) {
            case (.text(let s1, let c1), .text(let s2, let c2)) where s1 == s2:
                buffer.ops[buffer.ops.count - 1] = .text(stepIndex: s1, chunk: c1 + c2)
            case (.thought(let s1, let c1), .thought(let s2, let c2)) where s1 == s2:
                buffer.ops[buffer.ops.count - 1] = .thought(stepIndex: s1, chunk: c1 + c2)
            default:
                buffer.ops.append(op)
            }
        } else {
            buffer.ops.append(op)
        }

        if buffer.flushTask == nil {
            let gen = connectionGeneration
            let streamTok = activeStreamTokens[conversationId]
            buffer.flushTask = Task { [weak self] in
                try? await Task.sleep(for: .milliseconds(50))
                guard !Task.isCancelled, let self else { return }
                guard self.connectionGeneration == gen,
                      self.activeStreamTokens[conversationId] == streamTok else {
                    return
                }
                self.flushStreamDeltaBuffer(for: conversationId)
            }
        }
        streamDeltaBuffers[conversationId] = buffer
    }

    private func flushStreamDeltaBuffer(for conversationId: String) {
        guard let buffer = streamDeltaBuffers.removeValue(forKey: conversationId) else { return }
        buffer.flushTask?.cancel()
        guard !buffer.ops.isEmpty else { return }

        mutateMessage(conversationId: conversationId, messageId: buffer.assistantMessageId) { msg in
            for op in buffer.ops {
                switch op {
                case .thought(let stepIndex, let chunk):
                    guard !chunk.isEmpty else { continue }
                    msg.isWorkingPlaceholder = false
                    if msg.thinkingStartedAt == nil {
                        msg.thinkingStartedAt = Date()
                    }
                    msg.isThinkingActive = true
                    msg.thinking.append(chunk)
                    let now = Date()
                    if let stepIndex {
                        let segId = "live-think-\(stepIndex)"
                        if let idx = msg.timelineSegments.firstIndex(where: { $0.id == segId }) {
                            msg.timelineSegments[idx].text = (msg.timelineSegments[idx].text ?? "") + chunk
                            msg.timelineSegments[idx].isActive = true
                        } else {
                            for sIdx in msg.timelineSegments.indices where msg.timelineSegments[sIdx].kind == "thinking" && msg.timelineSegments[sIdx].isActive == true {
                                msg.timelineSegments[sIdx].isActive = false
                                msg.timelineSegments[sIdx].completedAt = now
                            }
                            msg.timelineSegments.append(
                                ChatTimelineSegment(
                                    id: segId,
                                    kind: "thinking",
                                    text: chunk,
                                    durationSeconds: nil,
                                    isActive: true,
                                    stepIndex: stepIndex,
                                    createdAt: now
                                )
                            )
                        }
                    } else if let lastIdx = msg.timelineSegments.indices.last,
                              msg.timelineSegments[lastIdx].kind == "thinking" {
                        msg.timelineSegments[lastIdx].text = (msg.timelineSegments[lastIdx].text ?? "") + chunk
                        msg.timelineSegments[lastIdx].isActive = true
                    } else {
                        for sIdx in msg.timelineSegments.indices where msg.timelineSegments[sIdx].kind == "thinking" && msg.timelineSegments[sIdx].isActive == true {
                            msg.timelineSegments[sIdx].isActive = false
                            msg.timelineSegments[sIdx].completedAt = now
                        }
                        msg.timelineSegments.append(
                            ChatTimelineSegment(
                                id: "live-think-u-\(msg.timelineSegments.count)",
                                kind: "thinking",
                                text: chunk,
                                durationSeconds: nil,
                                isActive: true,
                                stepIndex: nil,
                                createdAt: now
                            )
                        )
                    }

                case .text(let stepIndex, let chunk):
                    guard !chunk.isEmpty else { continue }
                    let now = Date()
                    msg.isWorkingPlaceholder = false
                    if msg.isThinkingActive {
                        msg.isThinkingActive = false
                        if let started = msg.thinkingStartedAt, msg.thinkingDurationSeconds == nil {
                            msg.thinkingDurationSeconds = max(0.1, now.timeIntervalSince(started))
                        }
                    }
                    // 进入正文输出即收尾活跃思考段，杜绝思考蓝点残留
                    for sIdx in msg.timelineSegments.indices where msg.timelineSegments[sIdx].kind == "thinking" && msg.timelineSegments[sIdx].isActive == true {
                        msg.timelineSegments[sIdx].isActive = false
                        msg.timelineSegments[sIdx].completedAt = now
                        if msg.timelineSegments[sIdx].durationSeconds == nil, let started = msg.timelineSegments[sIdx].createdAt {
                            msg.timelineSegments[sIdx].durationSeconds = max(0.1, now.timeIntervalSince(started))
                        }
                    }
                    msg.content.append(chunk)
                    if let stepIndex {
                        let segId = "live-text-\(stepIndex)"
                        if let idx = msg.timelineSegments.firstIndex(where: { $0.id == segId }) {
                            msg.timelineSegments[idx].text = (msg.timelineSegments[idx].text ?? "") + chunk
                            msg.timelineSegments[idx].completedAt = now
                        } else {
                            let cleaned = chunk.hasPrefix("\n\n") ? String(chunk.dropFirst(2)) : chunk
                            msg.timelineSegments.append(
                                ChatTimelineSegment(
                                    id: segId,
                                    kind: "text",
                                    text: cleaned,
                                    stepIndex: stepIndex,
                                    createdAt: now,
                                    completedAt: now
                                )
                            )
                        }
                    } else if let lastIdx = msg.timelineSegments.indices.last,
                              msg.timelineSegments[lastIdx].kind == "text" {
                        msg.timelineSegments[lastIdx].text = (msg.timelineSegments[lastIdx].text ?? "") + chunk
                        msg.timelineSegments[lastIdx].completedAt = now
                    } else {
                        let cleaned = chunk.hasPrefix("\n\n") ? String(chunk.dropFirst(2)) : chunk
                        msg.timelineSegments.append(
                            ChatTimelineSegment(
                                id: "live-text-u-\(msg.timelineSegments.count)",
                                kind: "text",
                                text: cleaned,
                                stepIndex: nil,
                                createdAt: now,
                                completedAt: now
                            )
                        )
                    }
                }
            }
        }
    }

    private func clearAllStreamDeltaBuffers() {
        for buffer in streamDeltaBuffers.values {
            buffer.flushTask?.cancel()
        }
        streamDeltaBuffers.removeAll()
    }

    private func applyStreamEvent(
        _ event: StreamEventPayload,
        conversationId: String,
        currentAssistantMessageId assistantMessageId: inout String,
        defaultModelLabel: String? = nil
    ) async {
        // 高频 text_delta / thought_delta 合并进 50ms 批处理缓冲，显著降低 SwiftUI 全树重绘开销
        if event.type == "thought_delta" {
            let chunk = event.delta ?? event.text ?? ""
            if !chunk.isEmpty {
                enqueueStreamDelta(
                    conversationId: conversationId,
                    assistantMessageId: assistantMessageId,
                    op: .thought(stepIndex: event.stepIndex, chunk: chunk)
                )
            }
            return
        }
        if event.type == "text_delta" {
            let chunk = event.delta ?? event.text ?? ""
            if !chunk.isEmpty {
                enqueueStreamDelta(
                    conversationId: conversationId,
                    assistantMessageId: assistantMessageId,
                    op: .text(stepIndex: event.stepIndex, chunk: chunk)
                )
            }
            return
        }

        // 任何非 delta 事件（切段、工具、替换、终态等）均先同步 flush 缓冲，保证时间线绝对有序
        flushStreamDeltaBuffer(for: conversationId)

        if event.type == "queued_ack" {
            var list = messagesByConversation[conversationId] ?? []
            if let cmid = event.clientMessageId, !cmid.isEmpty,
               let idx = list.lastIndex(where: { $0.role == .user && $0.clientMessageId == cmid }) {
                list[idx].deliveryStatus = .queued
                messagesByConversation[conversationId] = list
            } else if let text = event.text, !text.isEmpty,
                      let idx = list.lastIndex(where: { $0.role == .user && ($0.deliveryStatus == .sending || $0.deliveryStatus == .queued) && $0.content == text }) {
                list[idx].deliveryStatus = .queued
                messagesByConversation[conversationId] = list
            }
            return
        }

        if event.type == "user_message" {
            let incomingText = (event.text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            var list = messagesByConversation[conversationId] ?? []
            let matchedIdx: Int? = {
                if let cmid = event.clientMessageId, !cmid.isEmpty,
                   let idx = list.lastIndex(where: { $0.role == .user && $0.clientMessageId == cmid }) {
                    return idx
                }
                if !incomingText.isEmpty {
                    let tailStart = max(0, list.count - 4)
                    for idx in stride(from: list.count - 1, through: tailStart, by: -1) {
                        if list[idx].role == .user,
                           list[idx].deliveryStatus == .sending || list[idx].deliveryStatus == .queued,
                           list[idx].content == incomingText {
                            return idx
                        }
                    }
                }
                return nil
            }()

            let currentAssistIdx = list.firstIndex(where: { $0.id == assistantMessageId })
            let currentAssistHasContent: Bool = {
                guard let idx = currentAssistIdx else { return false }
                let m = list[idx]
                return !m.content.isEmpty || !m.thinking.isEmpty || !m.toolCalls.isEmpty || !m.timelineSegments.isEmpty || !m.planSteps.isEmpty || !m.artifacts.isEmpty
            }()

            if let mIdx = matchedIdx {
                list[mIdx].deliveryStatus = .sent
                if let cmid = event.clientMessageId, !cmid.isEmpty {
                    list[mIdx].clientMessageId = cmid
                }
                messagesByConversation[conversationId] = list

                // 若当前助手气泡位于这条插队用户消息之前，或旧气泡已有实质内容，则切分新回合避免新回复混进旧气泡
                let assistantPrecedesUser = (currentAssistIdx != nil && (currentAssistIdx ?? 0) < mIdx)
                if assistantPrecedesUser || currentAssistHasContent {
                    finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: assistantMessageId, error: nil)
                    var updatedList = messagesByConversation[conversationId] ?? []
                    let newAssistantId = UUID().uuidString
                    let newAssistant = ChatMessage(
                        id: newAssistantId,
                        role: .assistant,
                        content: "",
                        thinking: "",
                        isThinkingActive: false,
                        isStreaming: true,
                        modelLabel: defaultModelLabel,
                        isWorkingPlaceholder: true
                    )
                    updatedList.append(newAssistant)
                    messagesByConversation[conversationId] = updatedList
                    assistantMessageId = newAssistantId
                }
            } else if !incomingText.isEmpty {
                // 桌面端或其他设备插入的新用户消息：收尾旧助手气泡，插入新用户消息与新助手占位气泡
                if currentAssistHasContent {
                    finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: assistantMessageId, error: nil)
                } else {
                    removeEmptyAssistantPlaceholder(conversationId: conversationId, assistantMessageId: assistantMessageId)
                }
                var updatedList = messagesByConversation[conversationId] ?? []
                let remoteUserMsg = ChatMessage(
                    id: event.messageId ?? "remote-user-\(event.stepIndex ?? 0)-\(UUID().uuidString.prefix(6))",
                    role: .user,
                    content: incomingText,
                    deliveryStatus: .sent,
                    clientMessageId: event.clientMessageId
                )
                let newAssistantId = UUID().uuidString
                let newAssistant = ChatMessage(
                    id: newAssistantId,
                    role: .assistant,
                    content: "",
                    thinking: "",
                    isThinkingActive: false,
                    isStreaming: true,
                    modelLabel: defaultModelLabel,
                    isWorkingPlaceholder: true
                )
                updatedList.append(remoteUserMsg)
                updatedList.append(newAssistant)
                messagesByConversation[conversationId] = updatedList
                assistantMessageId = newAssistantId
            }
            return
        }

        if event.type == "compaction" {
            let isRunning = event.toolStatus == "running"
            let cpId = "stream-compaction-\(conversationId)-\(event.seq ?? 0)"
            var list = messagesByConversation[conversationId] ?? []
            if let existingIdx = list.lastIndex(where: { $0.role == .system && $0.systemKind == "compaction" && $0.isStreaming }) {
                list[existingIdx].content = event.text ?? (isRunning ? "正在压缩上下文…" : "上下文已压缩")
                list[existingIdx].isStreaming = isRunning
                list[existingIdx].compactionBeforeTokens = event.compactionBeforeTokens ?? list[existingIdx].compactionBeforeTokens
                list[existingIdx].compactionAfterTokens = event.compactionAfterTokens ?? list[existingIdx].compactionAfterTokens
                messagesByConversation[conversationId] = list
            } else {
                let cpMsg = ChatMessage(
                    id: cpId,
                    role: .system,
                    content: event.text ?? (isRunning ? "正在压缩上下文…" : "上下文已压缩"),
                    isStreaming: isRunning,
                    systemKind: "compaction",
                    compactionBeforeTokens: event.compactionBeforeTokens,
                    compactionAfterTokens: event.compactionAfterTokens
                )
                if let aIdx = list.firstIndex(where: { $0.id == assistantMessageId }) {
                    let cur = list[aIdx]
                    let hasSubstantialContent = !cur.content.isEmpty
                        || !cur.thinking.isEmpty
                        || !cur.toolCalls.isEmpty
                        || !cur.timelineSegments.isEmpty
                        || !cur.planSteps.isEmpty
                        || !cur.artifacts.isEmpty

                    if hasSubstantialContent {
                        // 与历史 CHECKPOINT 切分对齐：前半轮定稿，压缩条紧随其后，后续输出进入新助手气泡
                        finalizeAssistantMessage(conversationId: conversationId, assistantMessageId: assistantMessageId, error: nil)
                        var updatedList = messagesByConversation[conversationId] ?? []
                        let newAssistantId = UUID().uuidString
                        let newAssistant = ChatMessage(
                            id: newAssistantId,
                            role: .assistant,
                            content: "",
                            thinking: "",
                            isThinkingActive: false,
                            isStreaming: true,
                            modelLabel: defaultModelLabel ?? cur.modelLabel,
                            isWorkingPlaceholder: true
                        )
                        if let finalizedIdx = updatedList.firstIndex(where: { $0.id == assistantMessageId }) {
                            updatedList.insert(cpMsg, at: finalizedIdx + 1)
                            updatedList.insert(newAssistant, at: finalizedIdx + 2)
                        } else {
                            updatedList.append(cpMsg)
                            updatedList.append(newAssistant)
                        }
                        messagesByConversation[conversationId] = updatedList
                        assistantMessageId = newAssistantId
                    } else {
                        list.insert(cpMsg, at: aIdx)
                        messagesByConversation[conversationId] = list
                    }
                } else {
                    list.append(cpMsg)
                    messagesByConversation[conversationId] = list
                }
            }
            return
        }

        mutateMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
            switch event.type {
            case "working":
                msg.isWorkingPlaceholder = true

            case "focus_update":
                if let text = event.text, !text.isEmpty {
                    msg.focusText = text
                    msg.isWorkingPlaceholder = true
                }

            case "plan_update":
                if let steps = event.planSteps, !steps.isEmpty {
                    let now = Date()
                    msg.planSteps = steps
                    if let idx = msg.timelineSegments.firstIndex(where: { $0.kind == "plan" }) {
                        msg.timelineSegments[idx].planSteps = steps
                        msg.timelineSegments[idx].completedAt = now
                    } else {
                        let seg = ChatTimelineSegment(
                            id: "seg-plan-live",
                            kind: "plan",
                            planSteps: steps,
                            stepIndex: event.stepIndex,
                            createdAt: now,
                            completedAt: now
                        )
                        msg.timelineSegments.append(seg)
                    }
                }

            case "thought_done":
                let now = Date()
                msg.isThinkingActive = false
                if let explicit = event.durationSeconds {
                    msg.thinkingDurationSeconds = explicit
                } else if let started = msg.thinkingStartedAt {
                    msg.thinkingDurationSeconds = max(0.1, now.timeIntervalSince(started))
                }
                let segId = event.stepIndex.map { "live-think-\($0)" }
                for idx in msg.timelineSegments.indices where msg.timelineSegments[idx].kind == "thinking" {
                    if segId == nil || msg.timelineSegments[idx].id == segId {
                        msg.timelineSegments[idx].isActive = false
                        msg.timelineSegments[idx].completedAt = now
                        if let explicit = event.durationSeconds {
                            msg.timelineSegments[idx].durationSeconds = explicit
                        }
                    }
                }

            case "text_replace":
                let now = Date()
                let replacement = event.text ?? event.delta ?? ""
                msg.isWorkingPlaceholder = false
                if msg.isThinkingActive {
                    msg.isThinkingActive = false
                    if let started = msg.thinkingStartedAt, msg.thinkingDurationSeconds == nil {
                        msg.thinkingDurationSeconds = max(0.1, now.timeIntervalSince(started))
                    }
                }
                for idx in msg.timelineSegments.indices where msg.timelineSegments[idx].kind == "thinking" && msg.timelineSegments[idx].isActive == true {
                    msg.timelineSegments[idx].isActive = false
                    msg.timelineSegments[idx].completedAt = now
                }
                let cleaned = replacement.hasPrefix("\n\n") ? String(replacement.dropFirst(2)) : replacement
                if let stepIdx = event.stepIndex {
                    let segId = "live-text-\(stepIdx)"
                    if let idx = msg.timelineSegments.firstIndex(where: { $0.id == segId }) {
                        msg.timelineSegments[idx].text = cleaned
                        msg.timelineSegments[idx].completedAt = now
                    } else {
                        msg.timelineSegments.append(ChatTimelineSegment(
                            id: segId,
                            kind: "text",
                            text: cleaned,
                            stepIndex: stepIdx,
                            createdAt: now,
                            completedAt: now
                        ))
                    }
                } else if let lastTextIdx = msg.timelineSegments.lastIndex(where: { $0.kind == "text" }) {
                    msg.timelineSegments[lastTextIdx].text = cleaned
                    msg.timelineSegments[lastTextIdx].completedAt = now
                } else {
                    msg.timelineSegments.append(ChatTimelineSegment(
                        id: "live-text-0",
                        kind: "text",
                        text: cleaned,
                        createdAt: now,
                        completedAt: now
                    ))
                }
                let combinedText = msg.timelineSegments
                    .filter { $0.kind == "text" }
                    .compactMap(\.text)
                    .joined(separator: "\n\n")
                msg.content = combinedText.isEmpty ? replacement : combinedText

            case "tool_call_start":
                let now = Date()
                msg.isWorkingPlaceholder = false
                // 工具启动即收尾活跃思考段，杜绝思考行与工具行紧邻双蓝点
                if msg.isThinkingActive {
                    msg.isThinkingActive = false
                    if let started = msg.thinkingStartedAt, msg.thinkingDurationSeconds == nil {
                        msg.thinkingDurationSeconds = max(0.1, now.timeIntervalSince(started))
                    }
                }
                for idx in msg.timelineSegments.indices where msg.timelineSegments[idx].kind == "thinking" && msg.timelineSegments[idx].isActive == true {
                    msg.timelineSegments[idx].isActive = false
                    msg.timelineSegments[idx].completedAt = now
                    if msg.timelineSegments[idx].durationSeconds == nil, let started = msg.timelineSegments[idx].createdAt {
                        msg.timelineSegments[idx].durationSeconds = max(0.1, now.timeIntervalSince(started))
                    }
                }
                let tid = event.toolId ?? UUID().uuidString
                let item = ToolCallItem(
                    id: tid,
                    stepIndex: event.stepIndex,
                    name: event.toolName ?? "工具",
                    category: event.toolCategory,
                    verb: event.toolVerb,
                    summary: event.toolSummary ?? event.toolName ?? "执行操作",
                    arguments: event.toolArgs ?? "",
                    output: nil,
                    status: .running,
                    startedAt: now,
                    finishedAt: nil,
                    fileUri: event.fileUri,
                    startLine: event.startLine,
                    endLine: event.endLine,
                    diffAdditions: event.diffAdditions,
                    diffDeletions: event.diffDeletions,
                    exitCode: event.exitCode,
                    cwd: event.cwd,
                    resultCount: event.resultCount,
                    subagentConversationId: event.subagentConversationId,
                    isArtifact: event.isArtifact
                )
                if let idx = msg.toolCalls.firstIndex(where: { $0.id == tid }) {
                    msg.toolCalls[idx] = item
                } else {
                    msg.toolCalls.append(item)
                }
                let segId = "live-tool-\(tid)"
                if let idx = msg.timelineSegments.firstIndex(where: { $0.id == segId }) {
                    msg.timelineSegments[idx].tool = item
                } else {
                    msg.timelineSegments.append(ChatTimelineSegment(
                        id: segId,
                        kind: "tool",
                        tool: item,
                        stepIndex: event.stepIndex,
                        createdAt: now
                    ))
                }

            case "tool_call_update", "tool_call_result":
                msg.isWorkingPlaceholder = false
                let tid = event.toolId ?? msg.toolCalls.last?.id ?? UUID().uuidString
                let parsedStatus: ToolExecutionStatus
                switch event.toolStatus?.lowercased() {
                case "failed", "error": parsedStatus = .failed
                case "awaiting_approval", "awaitingapproval": parsedStatus = .awaitingApproval
                case "rejected": parsedStatus = .rejected
                case "running": parsedStatus = .running
                default: parsedStatus = event.type == "tool_call_result" ? .completed : .running
                }

                let updatedTool: ToolCallItem
                if let idx = msg.toolCalls.firstIndex(where: { $0.id == tid }) {
                    if let output = event.toolOutput {
                        if event.type == "tool_call_update" {
                            msg.toolCalls[idx].output = (msg.toolCalls[idx].output ?? "") + output
                        } else {
                            msg.toolCalls[idx].output = output
                        }
                    }
                    if let s = event.toolSummary, !s.isEmpty { msg.toolCalls[idx].summary = s }
                    if let v = event.toolVerb, !v.isEmpty { msg.toolCalls[idx].verb = v }
                    if let f = event.fileUri, !f.isEmpty { msg.toolCalls[idx].fileUri = f }
                    if let a = event.diffAdditions { msg.toolCalls[idx].diffAdditions = a }
                    if let d = event.diffDeletions { msg.toolCalls[idx].diffDeletions = d }
                    if let ec = event.exitCode { msg.toolCalls[idx].exitCode = ec }
                    if let rc = event.resultCount { msg.toolCalls[idx].resultCount = rc }
                    if let sub = event.subagentConversationId { msg.toolCalls[idx].subagentConversationId = sub }
                    msg.toolCalls[idx].status = parsedStatus
                    if parsedStatus == .completed || parsedStatus == .failed || parsedStatus == .rejected {
                        msg.toolCalls[idx].finishedAt = Date()
                    }
                    updatedTool = msg.toolCalls[idx]
                } else {
                    let item = ToolCallItem(
                        id: tid,
                        stepIndex: event.stepIndex,
                        name: event.toolName ?? "工具",
                        category: event.toolCategory,
                        verb: event.toolVerb,
                        summary: event.toolSummary ?? event.toolName ?? "工具执行",
                        arguments: event.toolArgs ?? "",
                        output: event.toolOutput,
                        status: parsedStatus,
                        startedAt: Date(),
                        finishedAt: parsedStatus == .completed ? Date() : nil,
                        fileUri: event.fileUri,
                        startLine: event.startLine,
                        endLine: event.endLine,
                        diffAdditions: event.diffAdditions,
                        diffDeletions: event.diffDeletions,
                        exitCode: event.exitCode,
                        cwd: event.cwd,
                        resultCount: event.resultCount,
                        subagentConversationId: event.subagentConversationId,
                        isArtifact: event.isArtifact
                    )
                    msg.toolCalls.append(item)
                    updatedTool = item
                }
                let segId = "live-tool-\(tid)"
                if let sidx = msg.timelineSegments.firstIndex(where: { $0.id == segId }) {
                    msg.timelineSegments[sidx].tool = updatedTool
                    if let finished = updatedTool.finishedAt {
                        msg.timelineSegments[sidx].completedAt = finished
                    }
                } else {
                    msg.timelineSegments.append(ChatTimelineSegment(
                        id: segId,
                        kind: "tool",
                        tool: updatedTool,
                        stepIndex: event.stepIndex,
                        createdAt: updatedTool.startedAt,
                        completedAt: updatedTool.finishedAt
                    ))
                }

            case "approval_request":
                let aid = event.approvalId ?? UUID().uuidString
                let approval = ApprovalRequestItem(
                    id: aid,
                    title: event.approvalTitle ?? "请求执行权限",
                    detail: event.approvalDetail ?? "",
                    commandOrPath: event.commandOrPath,
                    riskLevel: event.riskLevel ?? "normal",
                    decision: nil,
                    createdAt: Date()
                )
                if !msg.approvals.contains(where: { $0.id == aid }) {
                    msg.approvals.append(approval)
                }

            case "artifact_update":
                let artId = event.artifactId ?? UUID().uuidString
                let artifact = ArtifactItem(
                    id: artId,
                    title: event.artifactTitle ?? "文档产物",
                    kind: event.artifactKind ?? "markdown",
                    content: event.artifactContent ?? event.text ?? "",
                    summary: event.artifactSummary,
                    fileUri: event.fileUri,
                    userFacing: true,
                    requestFeedback: event.requestFeedback,
                    updatedAt: Date()
                )
                if let idx = msg.artifacts.firstIndex(where: { $0.id == artId }) {
                    msg.artifacts[idx] = artifact
                } else {
                    msg.artifacts.append(artifact)
                }

            case "error":
                let now = Date()
                let errText = event.error ?? "流式传输发生异常"
                msg.isWorkingPlaceholder = false
                msg.errorMessage = errText
                if !msg.timelineSegments.contains(where: { $0.kind == "error" && $0.text == errText }) {
                    msg.timelineSegments.append(ChatTimelineSegment(
                        id: "live-err-\(event.stepIndex ?? msg.timelineSegments.count)",
                        kind: "error",
                        text: errText,
                        stepIndex: event.stepIndex,
                        createdAt: now,
                        completedAt: now
                    ))
                }

            case "done":
                let now = Date()
                msg.isWorkingPlaceholder = false
                msg.isStreaming = false
                msg.isThinkingActive = false
                msg.focusText = nil
                msg.completedAt = now
                if let started = msg.thinkingStartedAt, msg.thinkingDurationSeconds == nil {
                    msg.thinkingDurationSeconds = max(0.1, now.timeIntervalSince(started))
                }
                for idx in msg.timelineSegments.indices where msg.timelineSegments[idx].kind == "thinking" {
                    msg.timelineSegments[idx].isActive = false
                    if msg.timelineSegments[idx].completedAt == nil {
                        msg.timelineSegments[idx].completedAt = now
                    }
                }

            default:
                break
            }
        }
    }

    private func finalizeAssistantMessage(conversationId: String, assistantMessageId: String, error: String?) {
        flushStreamDeltaBuffer(for: conversationId)
        mutateMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
            let now = Date()
            msg.isWorkingPlaceholder = false
            msg.isStreaming = false
            msg.isThinkingActive = false
            msg.focusText = nil
            if msg.completedAt == nil {
                msg.completedAt = now
            }
            if let started = msg.thinkingStartedAt, msg.thinkingDurationSeconds == nil {
                msg.thinkingDurationSeconds = max(0.1, now.timeIntervalSince(started))
            }
            for idx in msg.timelineSegments.indices {
                if msg.timelineSegments[idx].kind == "thinking" {
                    msg.timelineSegments[idx].isActive = false
                    if msg.timelineSegments[idx].completedAt == nil {
                        msg.timelineSegments[idx].completedAt = now
                    }
                } else if msg.timelineSegments[idx].kind == "tool", msg.timelineSegments[idx].tool?.status == .running {
                    msg.timelineSegments[idx].tool?.status = (error?.isEmpty == false) ? .failed : .completed
                    msg.timelineSegments[idx].tool?.finishedAt = now
                    msg.timelineSegments[idx].completedAt = now
                }
            }
            for idx in msg.toolCalls.indices where msg.toolCalls[idx].status == .running {
                msg.toolCalls[idx].status = (error?.isEmpty == false) ? .failed : .completed
                msg.toolCalls[idx].finishedAt = now
            }
            if let error, !error.isEmpty {
                msg.errorMessage = error
            }
        }
        // 同步结束活跃的 compaction 提示，避免异常中断后永久转圈
        if var list = messagesByConversation[conversationId] {
            var changed = false
            for idx in list.indices where list[idx].role == .system && list[idx].systemKind == "compaction" && list[idx].isStreaming {
                list[idx].isStreaming = false
                changed = true
            }
            if changed {
                messagesByConversation[conversationId] = list
            }
        }
    }

    private func mutateMessage(conversationId: String, messageId: String, _ mutation: (inout ChatMessage) -> Void) {
        guard var list = messagesByConversation[conversationId],
              let idx = list.firstIndex(where: { $0.id == messageId }) else { return }
        mutation(&list[idx])
        messagesByConversation[conversationId] = list
    }

    private func updateConversationRunState(
        conversationId: String,
        state: ConversationRunState,
        touchUpdateTime: Bool = false
    ) {
        guard let idx = conversations.firstIndex(where: { $0.id == conversationId }) else { return }
        var st = conversations[idx].state ?? ConversationState()
        let didChange = (st.runState != state)
        guard didChange else { return }
        st.runState = state
        if touchUpdateTime {
            st.updateTime = AntigravityDateCodec.format(Date())
        }
        conversations[idx].state = st
    }

    // MARK: - Scene Phase, Network & Adaptive Live Sync Engine

    func handleScenePhaseChange(_ phase: ScenePhase) {
        let active = (phase == .active)
        isSceneActive = active
        if active && networkMonitor.isConnected && selectedHost != nil {
            consecutiveOfflineChecks = 0
            Task { await connectActiveHost(silent: true) }
        }
    }

    func handleNetworkChange() {
        guard preferences.autoReconnect else { return }
        if networkMonitor.isConnected {
            if selectedHost != nil {
                consecutiveOfflineChecks = 0
                Task { await connectActiveHost(silent: true) }
            }
        } else if selectedHost != nil {
            isAntigravityOnline = false
            directHealth = .offline(reason: "无网络连接")
        }
    }

    private func nextSyncInterval() -> Duration {
        // 1. Bridge 离线：指数退避（15s -> 30s -> 60s），不频繁刷新打扰
        if !directHealth.isConnected {
            switch consecutiveOfflineChecks {
            case 0, 1: return .seconds(15)
            case 2: return .seconds(30)
            default: return .seconds(60)
            }
        }
        // 2. Bridge 在线但 Antigravity 桌面程序未运行：降频至 20s 探活
        if !isAntigravityOnline {
            return .seconds(20)
        }
        // 3. 在线活跃态：存在运行中任务或正在观看对话时 2.0s；空闲时 4.0s（revision 304 零开销）
        let hasRunning = (studioOverview?.runningConversations ?? 0) > 0 || conversations.contains(where: { $0.runState.isActive })
        if hasRunning || viewingConversationId != nil {
            return .seconds(2)
        }
        return .seconds(4)
    }

    private func startLiveSyncLoop() {
        liveSyncTask?.cancel()
        liveSyncTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                let delay = self.nextSyncInterval()
                try? await Task.sleep(for: delay)
                if Task.isCancelled { break }

                guard self.isSceneActive,
                      self.networkMonitor.isConnected,
                      let host = self.selectedHost else {
                    continue
                }

                if !self.directHealth.isConnected {
                    if self.preferences.autoReconnect {
                        await self.connectActiveHost(silent: true)
                    }
                    continue
                }

                guard let baseURL = self.effectiveBaseURL else { continue }
                let authToken = self.token(for: host)
                let loopGen = self.connectionGeneration
                let loopHostId = host.id

                do {
                    let timeout: TimeInterval = (self.activeEndpointKind == "外网远程") ? 5.0 : 2.5
                    let (health, ms) = try await self.apiClient.checkHealth(baseURL: baseURL, token: authToken, timeout: timeout)
                    guard self.selectedHostId == loopHostId && self.connectionGeneration == loopGen else { continue }
                    self.hostHealthSummary = health
                    self.directHealth = .connected(latencyMs: ms)
                    self.consecutiveOfflineChecks = 0

                    let agOnline = health.antigravityOnline ?? health.languageServerConnected ?? false
                    let becameOnline = !self.isAntigravityOnline && agOnline
                    self.isAntigravityOnline = agOnline

                    // 只有 Antigravity 在线（或刚切换为在线）时才高频同步 Studio、项目与会话列表
                    if agOnline || becameOnline {
                        let revChanged = health.studioRevision != nil && health.studioRevision != self.lastKnownStudioRevision
                        if revChanged || becameOnline || self.studioOverview == nil {
                            await self.refreshStudioOverview(force: becameOnline, silent: true)
                        }
                        if revChanged || becameOnline || self.projects.isEmpty {
                            await self.refreshProjects(force: false, silent: true)
                        }
                        await self.refreshConversations(includeArchived: true, silent: true)

                        if let viewingId = self.viewingConversationId,
                           !self.streamingConversationIds.contains(viewingId) {
                            let isViewingActive = self.conversations.first(where: { $0.id == viewingId })?.runState.isActive == true
                            let hasLocalMsgs = !(self.messagesByConversation[viewingId]?.isEmpty ?? true)
                            let lastHistAge = Date().timeIntervalSince(self.lastHistorySyncAtByConversation[viewingId] ?? .distantPast)
                            if self.historyLoadToken[viewingId] == nil,
                               (isViewingActive || revChanged || !hasLocalMsgs || lastHistAge >= 5.0) {
                                await self.loadConversationHistory(for: viewingId)
                            }
                            let lastTelAge = Date().timeIntervalSince(self.lastTelemetrySyncAtByConversation[viewingId] ?? .distantPast)
                            if isViewingActive || revChanged || self.telemetryByConversation[viewingId] == nil || lastTelAge >= 8.0 {
                                await self.loadConversationTelemetry(for: viewingId)
                            }
                        }
                    }
                } catch {
                    guard self.selectedHostId == loopHostId && self.connectionGeneration == loopGen else { continue }
                    // 抗瞬断：先立即做一次短复核或切换备用通道，避免单次抖动误离线
                    if self.preferences.autoReconnect {
                        await self.connectActiveHost(silent: true)
                    } else {
                        self.consecutiveOfflineChecks += 1
                        self.isAntigravityOnline = false
                        self.directHealth = .offline(reason: "连接已断开")
                    }
                }
            }
        }
    }

    func showBanner(_ message: String) {
        bannerToken &+= 1
        let token = bannerToken
        bannerDismissTask?.cancel()
        bannerMessage = message
        bannerDismissTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(3.2))
            guard !Task.isCancelled, let self, self.bannerToken == token else { return }
            withAnimation(.smooth) {
                self.bannerMessage = nil
            }
        }
    }

    // MARK: - Attention, Unread & Standby Synchronization

    /// 判断某条会话是否需要提醒用户（自动结合本地刚刚查看的乐观状态消除延迟）
    func isConversationNeedingAttention(_ conversation: RemoteConversation) -> Bool {
        guard !conversation.isArchived else { return false }
        if conversation.needsDecision {
            return true
        }
        guard conversation.hasUnread else { return false }
        if let localViewed = locallyViewedAtByConversation[conversation.id],
           let updated = conversation.updatedDate,
           localViewed >= updated.addingTimeInterval(-1.0) {
            return false
        }
        return true
    }

    var attentionConversations: [RemoteConversation] {
        var result: [RemoteConversation] = []
        var seen: Set<String> = []

        for conv in conversations where isConversationNeedingAttention(conv) {
            result.append(conv)
            seen.insert(conv.id)
        }
        for item in studioOverview?.attentionItems ?? [] where !seen.contains(item.id) {
            let isDecision = item.isDecision
            if !isDecision,
               let localViewed = locallyViewedAtByConversation[item.id],
               let updated = item.updatedAt.flatMap(AntigravityDateCodec.parse),
               localViewed >= updated.addingTimeInterval(-1.0) {
                continue
            }
            let mode = item.activityMode.flatMap(ConversationActivityMode.init(rawValue:)) ?? (isDecision ? .waiting : .idle)
            let synth = RemoteConversation(
                id: item.id,
                metadata: nil,
                annotations: ConversationAnnotations(title: item.title),
                state: ConversationState(
                    summary: item.label,
                    runState: mode == .running ? .running : .idle,
                    updateTime: item.updatedAt,
                    activityMode: mode,
                    hasUnread: !isDecision,
                    needsDecision: isDecision,
                    attentionKind: isDecision ? .decision : .unread,
                    attentionLabel: item.label,
                    backgroundTaskCount: item.backgroundTaskCount
                )
            )
            result.append(synth)
            seen.insert(item.id)
        }

        return result.sorted { lhs, rhs in
            if lhs.needsDecision != rhs.needsDecision { return lhs.needsDecision }
            return (lhs.updatedDate ?? .distantPast) > (rhs.updatedDate ?? .distantPast)
        }
    }

    var standbyConversations: [RemoteConversation] {
        var result: [RemoteConversation] = []
        var seen: Set<String> = []
        for conv in conversations where !conv.isArchived && conv.isStandby {
            result.append(conv)
            seen.insert(conv.id)
        }
        for item in studioOverview?.standbyItems ?? [] where !seen.contains(item.id) {
            result.append(
                RemoteConversation(
                    id: item.id,
                    metadata: nil,
                    annotations: ConversationAnnotations(title: item.title),
                    state: ConversationState(
                        summary: item.summary ?? "后台任务待命中",
                        runState: .idle,
                        updateTime: item.updatedAt,
                        activityMode: .standby,
                        hasUnread: false,
                        needsDecision: false,
                        attentionLabel: item.summary,
                        backgroundTaskCount: item.backgroundTaskCount
                    )
                )
            )
            seen.insert(item.id)
        }
        return result.sorted { ($0.updatedDate ?? .distantPast) > ($1.updatedDate ?? .distantPast) }
    }

    /// 底部胶囊红底数字角标总数（待决策 + 未查看新汇报）
    var attentionBadgeCount: Int {
        let fromLists = attentionConversations.count
        if fromLists > 0 { return fromLists }
        if !conversations.isEmpty || studioOverview != nil {
            return 0
        }
        return hostHealthSummary?.attentionCount ?? 0
    }

    var waitingDecisionCount: Int {
        attentionConversations.filter(\.needsDecision).count
    }

    var standbyCount: Int {
        standbyConversations.count
    }

    func markConversationViewed(_ conversationId: String) {
        let now = Date()
        let updatedFloor = conversations.first(where: { $0.id == conversationId })?.updatedDate ?? now
        let effectiveViewed = max(now, updatedFloor.addingTimeInterval(2.0))
        locallyViewedAtByConversation[conversationId] = effectiveViewed

        // 乐观即时消除本地未读红点（待决策状态仍由桌面端真实决策状态决定）
        if let idx = conversations.firstIndex(where: { $0.id == conversationId }) {
            var st = conversations[idx].state ?? ConversationState()
            if st.hasUnread == true || st.attentionKind == .unread {
                st.hasUnread = false
                if st.needsDecision != true && st.attentionKind == .unread {
                    st.attentionKind = nil
                }
                conversations[idx].state = st
            }
        }
        if var ov = studioOverview {
            let filtered = ov.attentionItems.filter { !($0.id == conversationId && !$0.isDecision) }
            if filtered.count != ov.attentionItems.count {
                ov.attentionItems = filtered
                ov.attentionCount = filtered.count
                ov.unreadConversations = filtered.filter { !$0.isDecision }.count
                studioOverview = ov
            }
        }

        guard let host = selectedHost, let baseURL = effectiveBaseURL else { return }
        let authToken = token(for: host)
        let gen = connectionGeneration
        let targetHostId = host.id
        Task { [weak self] in
            guard let self else { return }
            _ = try? await self.apiClient.markConversationViewed(
                baseURL: baseURL,
                token: authToken,
                conversationId: conversationId,
                viewedAt: effectiveViewed.timeIntervalSince1970
            )
            guard self.selectedHostId == targetHostId && self.connectionGeneration == gen else { return }
        }
    }

    func clearLocalCache() {
        messagesByConversation.removeAll()
        loadingHistoryConversationIds.removeAll()
        historyErrorByConversation.removeAll()
        historyETagByConversation.removeAll()
        historyLoadToken.removeAll()
        lastHistorySyncAtByConversation.removeAll()
        lastTelemetrySyncAtByConversation.removeAll()
        telemetryByConversation.removeAll()
        detectedModelByConversation.removeAll()
        locallyViewedAtByConversation.removeAll()
        clearMediaCache()
        studioOverview = nil
        lastKnownStudioRevision = nil
        if let url = studioCacheFileURL() {
            try? FileManager.default.removeItem(at: url)
        }
        showBanner("已清理本地会话与看台缓存")
    }

    // MARK: - Persistence

    private func studioCacheFileURL() -> URL? {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first?
            .appending(path: StorageKey.studioCacheFileName)
    }

    private func loadStudioCache() {
        guard let url = studioCacheFileURL(),
              let data = try? Data(contentsOf: url),
              let decoded = try? JSONDecoder().decode(StudioOverview.self, from: data) else {
            return
        }
        self.studioOverview = decoded
    }

    private func persistStudioCache(_ overview: StudioOverview) {
        guard let url = studioCacheFileURL() else { return }
        Task.detached(priority: .utility) {
            guard let data = try? JSONEncoder().encode(overview) else { return }
            try? data.write(to: url, options: .atomic)
        }
    }

    private func persistPreferences() {
        if let data = try? JSONEncoder().encode(preferences) {
            UserDefaults.standard.set(data, forKey: StorageKey.preferences)
        }
        notifyWatchSnapshotChanged()
    }

    private func persistHosts() {
        if let data = try? JSONEncoder().encode(hosts) {
            UserDefaults.standard.set(data, forKey: StorageKey.hosts)
        }
        notifyWatchSnapshotChanged()
    }

    private func persistSelectedHostId() {
        UserDefaults.standard.set(selectedHostId?.uuidString, forKey: StorageKey.selectedHostId)
        notifyWatchSnapshotChanged()
    }

    /// 供主工程接入 WatchSyncBridge.swift 后一键同步主机列表、Token 与核心偏好至 Apple Watch
    func notifyWatchSnapshotChanged() {
        WatchSyncBridge.shared.pushSnapshot(
            hosts: hosts,
            selectedHostId: selectedHostId,
            preferences: preferences
        )
        NotificationCenter.default.post(name: .antigravityWatchSyncNeeded, object: self)
    }
}
